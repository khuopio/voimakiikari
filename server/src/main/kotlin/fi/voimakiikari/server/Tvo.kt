package fi.voimakiikari.server

import fi.voimakiikari.registry.Category
import fi.voimakiikari.registry.Dataset
import fi.voimakiikari.registry.Kind
import fi.voimakiikari.registry.Tier
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.coroutineContext

/**
 * Olkiluoto unit output from TVO's own website. This is the endpoint behind the
 * production figures on tvo.fi; it is undocumented and has no published terms of
 * its own, so it is polled gently, identifies itself, and can be switched off
 * with `TVO_ENABLED=false` without touching anything else.
 *
 * The answer is XML with Key/Value pairs per unit (`ol1`, `ol2`, `ol3`, gross MW) plus
 * TimeCreated/TimeModified stamps that are simply the time of the request, so the
 * fetch time (to the minute) is used as the sample time.
 *
 * The values are stored like measured Fingrid series, under ids that Fingrid does
 * not use, and are readable through `/history?series=nuclear.OL1,nuclear.OL2,nuclear.OL3`.
 * They are not in `/snapshot`, so the app and the web app are unaffected.
 */
object TvoSeries {
    /** Unit element name in TVO's answer to the stored series. */
    val units: Map<String, Dataset> = linkedMapOf(
        "ol1" to dataset(900_001, "nuclear.OL1"),
        "ol2" to dataset(900_002, "nuclear.OL2"),
        "ol3" to dataset(900_003, "nuclear.OL3"),
    )
    val datasets: List<Dataset> = units.values.toList()

    private val byKey = datasets.associateBy { it.key }
    private val byId = datasets.associateBy { it.id }

    fun dataset(key: String): Dataset? = byKey[key]
    fun dataset(id: Int): Dataset? = byId[id]

    private fun dataset(id: Int, key: String) =
        Dataset(id = id, key = key, unit = "MW", periodMin = 1, category = Category.PRODUCTION, tier = Tier.T2, kind = Kind.MEASURED)
}

class TvoClient(
    private val http: HttpClient,
    private val url: String = DEFAULT_URL,
) {
    /** Unit element name (`ol1`…) to MW. */
    suspend fun fetch(): Map<String, Double> {
        // Same request the friend's curl makes: POST with a JSON content type and a "." body.
        val response = http.post(url) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            header(HttpHeaders.Accept, "application/xml, text/xml, */*")
            setBody(TextContent(".", ContentType.Application.Json))
        }
        if (response.status.value !in 200..299) throw IllegalStateException("TVO answered HTTP ${response.status.value}")
        return parse(response.bodyAsText())
    }

    companion object {
        const val DEFAULT_URL = "https://www.tvo.fi/api/jaettu/blocks/haesahkontuotanto.srv"
        const val USER_AGENT = "Voimakiikari cache server (+https://voimakiikari.fi)"

        // The live answer (seen 17.12.2026) is a <Stato> document whose <ExtraData> holds
        // <Key>ol1</Key><Value>893.8</Value> pairs. Also accepted, in case it changes:
        // <ol1>893.8</ol1> (with or without attributes) and JSON "ol1": 893.8 or "ol1": "893,8".
        private val KEY_VALUE_UNIT = Regex(
            """<Key\b[^>]*>\s*(ol[1-9])\s*</Key\s*>\s*<Value\b[^>]*>\s*(-?\d+(?:[.,]\d+)?)\s*</Value\s*>""",
            RegexOption.IGNORE_CASE,
        )
        private val XML_UNIT = Regex("""<(ol[1-9])\b[^>]*>\s*(-?\d+(?:[.,]\d+)?)\s*</\1\s*>""", RegexOption.IGNORE_CASE)
        private val JSON_UNIT = Regex(""""(ol[1-9])"\s*:\s*"?(-?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)

        /** Parses the answer; throws when no known unit is in it, so a format change shows up as an error. */
        fun parse(body: String): Map<String, Double> {
            val out = linkedMapOf<String, Double>()
            for (re in listOf(KEY_VALUE_UNIT, XML_UNIT, JSON_UNIT)) {
                for (m in re.findAll(body)) {
                    val unit = m.groupValues[1].lowercase()
                    if (unit !in TvoSeries.units) continue
                    val mw = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: continue
                    out.putIfAbsent(unit, mw)
                }
                if (out.isNotEmpty()) break
            }
            if (out.isEmpty()) throw IllegalStateException("TVO answer has no ol1/ol2/ol3 values (format changed?): ${body.take(200)}")
            return out
        }
    }
}

/** Polls TVO every [interval] and stores one sample per unit. */
class TvoPoller(
    private val fetch: suspend () -> Map<String, Double>,
    private val store: Store,
    private val clock: Clock,
    val interval: Duration = DEFAULT_INTERVAL,
) {
    private val log = LoggerFactory.getLogger(TvoPoller::class.java)

    @Volatile var lastSuccess: Instant? = null
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var lastValues: Map<String, Double> = emptyMap()
        private set

    suspend fun run() {
        while (coroutineContext.isActive) {
            pollOnce()
            delay(interval.toMillis())
        }
    }

    suspend fun pollOnce() {
        val now = clock.instant()
        try {
            val values = fetch()
            val t = now.truncatedTo(ChronoUnit.MINUTES)
            for ((unit, mw) in values) {
                val ds = TvoSeries.units[unit] ?: continue
                store.upsertSamples(ds.id, listOf(Point(t, mw)))
            }
            if (lastError != null) log.info("TVO fetch works again")
            lastValues = values
            lastSuccess = now
            lastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (lastError == null) log.warn("TVO fetch failed: {}", e.message)
            lastError = e.message ?: e::class.simpleName
        }
    }

    companion object {
        val DEFAULT_INTERVAL: Duration = Duration.ofMinutes(5)
    }
}
