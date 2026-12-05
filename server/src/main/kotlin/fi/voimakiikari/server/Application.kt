package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Everything the HTTP layer reads. */
class ServerState(
    val store: Store,
    val clock: Clock,
    val poller: Poller?,
    val limiter: RateLimiter?,
    val priceSourceName: String,
) {
    val snapshots = SnapshotBuilder(store, clock)
    val history = HistoryBuilder(store, clock)

    @Volatile private var cached: Pair<Instant, String>? = null

    /** The snapshot changes at most every few minutes, so build it at most every 10 s. */
    fun snapshotJson(): String {
        val now = clock.instant()
        cached?.let { (at, body) -> if (Duration.between(at, now) < SNAPSHOT_TTL) return body }
        val body = snapshots.build().toString()
        cached = now to body
        return body
    }

    companion object {
        private val SNAPSHOT_TTL: Duration = Duration.ofSeconds(10)
    }
}


fun Application.module(state: ServerState) {
    install(Compression) { gzip() }

    routing {
        get("/snapshot") {
            call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 15, visibility = CacheControl.Visibility.Public))
            call.respondText(state.snapshotJson(), ContentType.Application.Json)
        }
        get("/history") {
            val params = call.request.queryParameters.names().associateWith { call.request.queryParameters[it] }
            try {
                val body = state.history.build(params)
                call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 60, visibility = CacheControl.Visibility.Public))
                call.respondText(body.toString(), ContentType.Application.Json)
            } catch (e: BadRequestException) {
                call.respondText(error(e.message ?: "bad request").toString(), ContentType.Application.Json, HttpStatusCode.BadRequest)
            }
        }
        get("/health") {
            val body = buildJsonObject {
                put("status", "ok")
                put("time", state.clock.instant().toString())
                put("priceSource", state.priceSourceName)
                put("fingridCallsLast24h", state.limiter?.callsInLast24h())
                put("plannedCallsPerDay", Registry.callsPerDay())
                putJsonObject("datasets") {
                    state.poller?.status()?.forEach { (id, s) ->
                        putJsonObject(id.toString()) {
                            put("lastSuccess", s.lastSuccess?.toString())
                            put("nextDue", s.nextDue?.toString())
                            put("lastError", s.lastError)
                        }
                    }
                }
            }
            call.respondText(body.toString(), ContentType.Application.Json)
        }
        get("/") {
            call.respondText(
                "Voimakiikari cache server. Endpoints: /snapshot, /history?series=flow.SE1&range=24h, /health. " +
                    "Data: Fingrid open data (CC BY 4.0) and ENTSO-E Transparency Platform.",
            )
        }
    }
}

private fun error(message: String): JsonObject = buildJsonObject { put("error", message) }

