package fi.voimakiikari.server

import fi.voimakiikari.registry.Kind
import fi.voimakiikari.registry.Registry
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.cacheControl
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import java.time.Clock
import java.util.Base64
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

/** Everything the HTTP layer reads. */
class ServerState(
    val store: Store,
    val clock: Clock,
    val poller: Poller?,
    val limiter: RateLimiter?,
    val priceSourceName: String,
    val startedAt: Instant = clock.instant(),
    val historyPerMinute: Int = 120,
    val prices: PricePoller? = null,
    val tvo: TvoPoller? = null,
    val units: EntsoeUnitPoller? = null,
    val outages: OutagePoller? = null,
    val events: FrequencyEventLog? = null,
    val usage: UsageStats? = null,
    val releases: GitHubReleases? = null,
    val statsPath: String? = null,
    val statsPassword: String? = null,
) {
    val snapshots = SnapshotBuilder(store, clock)
    val history = HistoryBuilder(store, clock)

    @Volatile private var cached: Pair<Instant, String>? = null

    /** The snapshot changes at most every few minutes, so build it at most every 10 s. */
    fun snapshotJson(): String {
        val now = clock.instant()
        cached?.let { (at, body) -> if (Duration.between(at, now) < SNAPSHOT_TTL) return body }
        val outageSummary = outages?.let { "outages" to OutageJson.summary(it, now) }
        val body = JsonObject(snapshots.build() + listOfNotNull(outageSummary) + ("serverStatus" to feedStatus(now)) + ("serverVersion" to JsonPrimitive(Version.current))).toString()
        cached = now to body
        return body
    }

    /**
     * The short, public view of the data feeds that the app shows as a status note:
     * `fingrid.state` is ok, degraded (some series not updating), paused (after a 429/403)
     * or off (polling disabled); `entsoe.state` is ok, failing or not_configured.
     */
    fun feedStatus(now: Instant = clock.instant()): JsonObject {
        val stale = poller?.staleDatasets(now) ?: emptyList()
        val paused = poller?.pausedUntil?.takeIf { it.isAfter(now) }
        val fingrid = when {
            poller == null -> "off"
            paused != null -> "paused"
            stale.isNotEmpty() -> "degraded"
            else -> "ok"
        }
        val entsoe = when {
            prices == null || !prices.configured -> "not_configured"
            prices.failing(now) -> "failing"
            else -> "ok"
        }
        return buildJsonObject {
            put("status", if (fingrid == "ok" && entsoe != "failing") "ok" else "degraded")
            putJsonObject("fingrid") {
                put("state", fingrid)
                put("staleDatasets", stale.size)
                put("pausedUntil", paused?.toString())
            }
            putJsonObject("entsoe") {
                put("state", entsoe)
                put("lastSuccess", prices?.lastSuccess?.toString())
            }
        }
    }

    companion object {
        private val SNAPSHOT_TTL: Duration = Duration.ofSeconds(10)
    }
}


fun Application.module(state: ServerState) {
    install(Compression) { gzip() }
    // Caddy sets X-Forwarded-For to the real client address; the app port is only reachable through Caddy.
    install(XForwardedHeaders) { useLastProxy() }
    install(RateLimit) {
        register(HISTORY_LIMIT) {
            rateLimiter(limit = state.historyPerMinute, refillPeriod = 1.minutes)
            requestKey { call -> call.request.origin.remoteHost }
        }
    }

    routing {
        get("/snapshot") {
            countUsage(state, "snapshot")
            call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 15, visibility = CacheControl.Visibility.Public))
            call.respondText(state.snapshotJson(), ContentType.Application.Json)
        }
        rateLimit(HISTORY_LIMIT) { get("/history") {
            countUsage(state, "history")
            val params = call.request.queryParameters.names().associateWith { call.request.queryParameters[it] }
            try {
                val body = state.history.build(params)
                call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 60, visibility = CacheControl.Visibility.Public))
                call.respondText(body.toString(), ContentType.Application.Json)
            } catch (e: BadRequestException) {
                call.respondText(error(e.message ?: "bad request").toString(), ContentType.Application.Json, HttpStatusCode.BadRequest)
            }
        } }
        if (state.usage != null && state.statsPath != null) rateLimit(HISTORY_LIMIT) { get(state.statsPath) {
            call.response.header("X-Robots-Tag", "noindex, nofollow")
            call.response.cacheControl(CacheControl.NoStore(null))
            if (!statsAuthorized(call.request.headers[HttpHeaders.Authorization], state.statsPassword)) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Basic realm=\"Voimakiikari\", charset=\"UTF-8\"")
                call.respondText("Login needed", status = HttpStatusCode.Unauthorized)
                return@get
            }
            val days = call.request.queryParameters["days"]?.toIntOrNull()?.coerceIn(1, 366) ?: 30
            val usage = state.usage
            val today = usage.today()
            val html = StatsPage.render(usage.rows(today.minusDays(days - 1L)), today, days, state.releases, "Helsinki")
            call.respondText(html, ContentType.Text.Html.withCharset(Charsets.UTF_8))
        } }
        get("/outages") {
            countUsage(state, "outages")
            val poller = state.outages
            if (poller == null) {
                call.respondText(error("outages are not configured").toString(), ContentType.Application.Json, HttpStatusCode.NotFound)
                return@get
            }
            val days = call.request.queryParameters["days"]?.toLongOrNull()?.coerceIn(1, 30) ?: 7
            call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 60, visibility = CacheControl.Visibility.Public))
            call.respondText(OutageJson.list(poller, state.clock.instant(), days).toString(), ContentType.Application.Json)
        }
        get("/events") {
            countUsage(state, "events")
            val log = state.events
            if (log == null) {
                call.respondText(error("the event log is not running").toString(), ContentType.Application.Json, HttpStatusCode.NotFound)
                return@get
            }
            val days = call.request.queryParameters["days"]?.toLongOrNull()?.coerceIn(1, FrequencyEventLog.KEEP.toDays()) ?: 7
            call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 60, visibility = CacheControl.Visibility.Public))
            call.respondText(log.json(days).toString(), ContentType.Application.Json)
        }
        get("/health") {
            call.response.cacheControl(CacheControl.NoCache(null))
            call.respondText(state.healthJson().toString(), ContentType.Application.Json)
        }
        get("/") {
            call.respondText(
                "Voimakiikari cache server. Endpoints: /snapshot, /history?series=flow.SE1&range=24h, /outages?days=7, /events?days=7, /health. " +
                    "Data: Fingrid open data (CC BY 4.0), ENTSO-E Transparency Platform, and Olkiluoto unit output from tvo.fi.",
            )
        }
    }
}

private val HISTORY_LIMIT = RateLimitName("history")

private fun RoutingContext.countUsage(state: ServerState, endpoint: String) {
    val usage = state.usage ?: return
    val headers = call.request.headers
    runCatching {
        usage.record(endpoint, call.request.origin.remoteHost, headers[HttpHeaders.UserAgent], headers["X-Voimakiikari-Client"], headers["X-Voimakiikari-View"])
    }
}

/** No password set: open (the address itself is the secret). Otherwise basic auth with any user name. */
internal fun statsAuthorized(authorization: String?, password: String?): Boolean {
    if (password.isNullOrEmpty()) return true
    val encoded = authorization?.takeIf { it.startsWith("Basic ", ignoreCase = true) }?.substring(6)?.trim() ?: return false
    val decoded = runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return false
    val given = decoded.substringAfter(':', "")
    return MessageDigest.isEqual(given.toByteArray(), password.toByteArray())
}

/**
 * Always answered with 200 so the container healthcheck only reflects whether the
 * server is up; `status` is `degraded` when Fingrid polling is paused, a dataset's
 * fetches keep failing (`fingrid.staleDatasets`), a dataset's newest data is too old
 * although fetches work (`fingrid.staleData`, see [DataFreshness]), or the day-ahead
 * prices do not reach far enough (`entsoe.pricesStale`). That is what an outside
 * monitor should alert on; `staleDataCount` sums the last two.
 */
internal suspend fun ServerState.healthJson(): JsonObject {
    val now = clock.instant()
    val stale = poller?.staleDatasets(now) ?: emptyList()
    val paused = poller?.pausedUntil?.takeIf { it.isAfter(now) }
    val counts = poller?.counters?.snapshot()
    val freshness = poller?.dataFreshness(now) ?: emptyMap()
    val oldData = freshness.filterValues { it.stale }.keys.toList()
    val priceFreshness = prices?.takeIf { it.configured }?.let { DataFreshness.checkPrices(store, now) }
    val pricesStale = priceFreshness?.stale == true
    val healthy = stale.isEmpty() && paused == null && oldData.isEmpty() && !pricesStale
    return buildJsonObject {
        put("status", if (healthy) "ok" else "degraded")
        put("version", Version.current)
        put("staleDataCount", oldData.size + if (pricesStale) 1 else 0)
        put("time", now.toString())
        put("startedAt", startedAt.toString())
        put("uptimeSeconds", Duration.between(startedAt, now).seconds)
        put("dbSizeBytes", store.sizeBytes())
        put("priceSource", priceSourceName)
        put("feeds", feedStatus(now))
        putJsonObject("entsoe") {
            put("lastSuccess", prices?.lastSuccess?.toString())
            put("lastError", prices?.lastError)
            put("pricesThrough", priceFreshness?.newest?.toString())
            put("pricesStale", priceFreshness?.stale)
        }
        putJsonObject("fingrid") {
            put("callsLast24h", limiter?.callsInLast24h())
            put("plannedCallsPerDay", Registry.callsPerDay())
            put("pausedUntil", paused?.toString())
            put("okSinceStart", counts?.ok)
            put("failedSinceStart", counts?.failed)
            put("rateLimited429SinceStart", counts?.rateLimited)
            put("quota403SinceStart", counts?.quota)
            put("last429", poller?.lastRateLimitAt?.toString())
            put("last403", poller?.lastQuotaAt?.toString())
            putJsonArray("staleDatasets") { stale.forEach { add(it) } }
            putJsonArray("staleData") { oldData.forEach { add(it) } }
        }
        // Unofficial source: reported here, but never changes the top-level status.
        putJsonObject("tvo") {
            put("enabled", tvo != null)
            put("lastSuccess", tvo?.lastSuccess?.toString())
            put("lastError", tvo?.lastError)
            putJsonObject("lastMw") { tvo?.lastValues?.forEach { (unit, mw) -> put(unit, mw) } }
        }
        // Loviisa units from ENTSO-E; reported here, never changes the top-level status.
        putJsonObject("entsoeUnits") {
            put("enabled", units != null)
            put("lastSuccess", units?.lastSuccess?.toString())
            put("lastError", units?.lastError)
            put("note", units?.note?.invoke())
            putJsonArray("unitsSeen") { units?.unitsSeen?.forEach { add(it) } }
        }
        // Production outages from ENTSO-E; reported here, never changes the top-level status.
        putJsonObject("outages") {
            put("enabled", outages != null)
            put("lastSuccess", outages?.lastSuccess?.toString())
            put("lastError", outages?.lastError)
            put("note", outages?.note?.invoke())
            put("known", outages?.outages?.size)
            put("activeNow", outages?.outages?.count { it.activeAt(now) })
            put("transmissionLastSuccess", outages?.transmissionLastSuccess?.toString())
            put("transmissionLastError", outages?.transmissionLastError)
            put("transmissionNote", outages?.transmissionNote?.invoke())
            put("transmissionKnown", outages?.transmission?.size)
        }
        // The frequency event log; reported here, never changes the top-level status.
        putJsonObject("events") {
            put("lastRun", events?.lastRun?.toString())
            put("lastError", events?.lastError)
            put("nordicLastSuccess", events?.nordicLastSuccess?.toString())
            put("nordicNote", events?.nordicNote)
            put("schedulesLastSuccess", events?.schedulesLastSuccess?.toString())
            put("schedulesNote", events?.schedulesNote)
        }
        // Kept at the top level for anything that already reads it.
        put("fingridCallsLast24h", limiter?.callsInLast24h())
        put("plannedCallsPerDay", Registry.callsPerDay())
        putJsonObject("datasets") {
            poller?.status()?.forEach { (id, s) ->
                putJsonObject(id.toString()) {
                    put("lastSuccess", s.lastSuccess?.toString())
                    put("nextDue", s.nextDue?.toString())
                    put("lastError", s.lastError)
                    freshness[id]?.let { f ->
                        val forecast = Registry.dataset(id)?.kind == Kind.FORECAST
                        put("newestData", f.newest?.toString())
                        put(if (forecast) "dataAheadMinutes" else "dataAgeMinutes", f.minutes)
                        put(if (forecast) "minAheadMinutes" else "maxAgeMinutes", f.limitMinutes)
                        put("dataStale", f.stale)
                    }
                }
            }
        }
    }
}

private fun error(message: String): JsonObject = buildJsonObject { put("error", message) }

