package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.coroutines.coroutineContext

/** Where day-ahead prices come from. Swap implementations without touching the rest of the server. */
interface PriceSource {
    val name: String
    suspend fun dayAhead(from: Instant, to: Instant): List<PricePoint>
}

/** Used until an ENTSO-E key is available: no prices, and the snapshot shows null. */
object NoPriceSource : PriceSource {
    override val name = "none"
    override suspend fun dayAhead(from: Instant, to: Instant): List<PricePoint> = emptyList()
}

/**
 * ENTSO-E Transparency Platform, document type A44 (day-ahead prices) for the
 * Finnish bidding zone. The token goes in the `securityToken` query parameter,
 * which is how ENTSO-E's REST API takes it.
 */
class EntsoePriceSource(
    private val http: HttpClient,
    private val baseUrl: String,
    private val token: String,
    private val area: String = FINLAND_AREA,
) : PriceSource {
    override val name = "entsoe"

    override suspend fun dayAhead(from: Instant, to: Instant): List<PricePoint> {
        val response = http.get(baseUrl) {
            parameter("documentType", "A44")
            parameter("in_Domain", area)
            parameter("out_Domain", area)
            parameter("contract_MarketAgreement.type", "A01")
            parameter("periodStart", PERIOD_FORMAT.format(from))
            parameter("periodEnd", PERIOD_FORMAT.format(to))
            parameter("securityToken", token)
        }
        val body = response.bodyAsText()
        if (response.status.value !in 200..299) {
            // An Acknowledgement document with reason 999 means "no data yet", for example before tomorrow's auction.
            if (body.contains("Acknowledgement_MarketDocument")) return emptyList()
            throw IllegalStateException("ENTSO-E answered HTTP ${response.status.value}")
        }
        return parseA44(body)
    }

    companion object {
        const val FINLAND_AREA = "10YFI-1--------U"
        internal val PERIOD_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC)

        /**
         * Parses a Publication_MarketDocument. Handles both curve types: A01 lists
         * every position, A03 omits positions whose price repeats the previous one,
         * so gaps are filled forward up to the end of the period.
         */
        fun parseA44(xml: String): List<PricePoint> =
            parseSteps(xml, "price.amount").map { PricePoint(it.start, it.end, it.value) }

        /** The values in the points' [valueTag], oldest first; empty for an Acknowledgement. */
        internal fun parseSteps(xml: String, valueTag: String): List<MarketStep> {
            val doc = parseEntsoeXml(xml)
            if (doc.documentElement.tagName.endsWith("Acknowledgement_MarketDocument")) return emptyList()
            val result = sortedMapOf<Instant, MarketStep>()
            for (series in doc.documentElement.childElements("TimeSeries")) {
                for (period in series.childElements("Period")) {
                    val interval = period.childElements("timeInterval").firstOrNull() ?: continue
                    val start = Instant.parse(normalise(interval.childText("start") ?: continue))
                    val end = Instant.parse(normalise(interval.childText("end") ?: continue))
                    val step = Duration.parse(period.childText("resolution") ?: continue)
                    val byPosition = period.childElements("Point").mapNotNull { p ->
                        val pos = p.childText("position")?.toIntOrNull() ?: return@mapNotNull null
                        val value = p.childText(valueTag)?.toDoubleOrNull() ?: return@mapNotNull null
                        pos to value
                    }.toMap()
                    val slots = (Duration.between(start, end).seconds / step.seconds).toInt()
                    var last: Double? = null
                    for (pos in 1..slots) {
                        val value = byPosition[pos] ?: last ?: continue
                        last = value
                        val s = start.plus(step.multipliedBy((pos - 1).toLong()))
                        // Several TimeSeries can cover the same period; keep the first.
                        result.putIfAbsent(s, MarketStep(s, s.plus(step), value))
                    }
                }
            }
            return result.values.toList()
        }
    }
}

/** One value of a Publication_MarketDocument, in force from [start] to [end]. */
data class MarketStep(val start: Instant, val end: Instant, val value: Double)

/** ENTSO-E writes times like `2026-12-04T23:00Z`, without seconds. */
internal fun normalise(t: String): String =
    if (Regex("""T\d\d:\d\dZ$""").containsMatchIn(t)) t.replace("Z", ":00Z") else t

internal fun Element.childElements(localName: String): List<Element> {
    val out = mutableListOf<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) {
        val n = nodes.item(i)
        if (n.nodeType == Node.ELEMENT_NODE && n.nodeName.substringAfter(':') == localName) out += n as Element
    }
    return out
}

internal fun Element.childText(localName: String): String? = childElements(localName).firstOrNull()?.textContent?.trim()

/** Parses ENTSO-E XML safely (no DTDs, no entity expansion). */
internal fun parseEntsoeXml(xml: String): org.w3c.dom.Document {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        isExpandEntityReferences = false
    }
    return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
}

/** Fetches yesterday, today and tomorrow (Helsinki days) every [interval]. */
class PricePoller(
    private val source: PriceSource,
    private val store: Store,
    private val clock: Clock,
    private val interval: Duration = Duration.ofMinutes(30),
) {
    private val log = LoggerFactory.getLogger(PricePoller::class.java)

    /** Last fetch that worked, and the error of the last one that did not (cleared on success). */
    @Volatile var lastSuccess: Instant? = null
        private set
    @Volatile var lastError: String? = null
        private set
    val startedAt: Instant = clock.instant()
    val configured: Boolean get() = source !== NoPriceSource

    /** True when no fetch has worked for three intervals (counted from start-up before the first). */
    fun failing(now: Instant = clock.instant()): Boolean =
        configured && Duration.between(lastSuccess ?: startedAt, now) > interval.multipliedBy(3)

    suspend fun run() {
        if (source === NoPriceSource) {
            log.info("No price source configured; day-ahead prices stay empty until ENTSOE_API_KEY is set")
            return
        }
        while (coroutineContext.isActive) {
            pollOnce()
            delay(interval.toMillis())
        }
    }

    suspend fun pollOnce() {
        val today = LocalDate.now(clock.withZone(HELSINKI))
        val from = today.minusDays(1).atStartOfDay(HELSINKI).toInstant()
        val to = today.plusDays(2).atStartOfDay(HELSINKI).toInstant()
        try {
            store.upsertPrices(source.dayAhead(from, to))
            lastSuccess = clock.instant()
            lastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: e::class.simpleName
            log.warn("Price fetch from {} failed: {}", source.name, e.message)
        }
    }

    companion object {
        val HELSINKI: ZoneId = ZoneId.of("Europe/Helsinki")
    }
}

fun priceSourceFor(config: Config, http: HttpClient): PriceSource = when (config.priceSource) {
    "none" -> NoPriceSource
    "entsoe" -> EntsoePriceSource(http, config.entsoeBaseUrl, requireNotNull(config.entsoeApiKey) { "PRICE_SOURCE=entsoe needs ENTSOE_API_KEY" })
    else -> config.entsoeApiKey?.let { EntsoePriceSource(http, config.entsoeBaseUrl, it) } ?: NoPriceSource
}
