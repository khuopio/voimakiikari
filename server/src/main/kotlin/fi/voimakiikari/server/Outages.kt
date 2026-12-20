package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/** One stretch of time with the same available capacity. */
data class AvailablePeriod(val start: Instant, val end: Instant, val availableMw: Double)

/**
 * One unavailability message (REMIT outage) for a Finnish production or generation unit,
 * as the ENTSO-E Transparency Platform republishes it (15.1.A–D, document types A77/A80).
 */
data class Outage(
    /** The document's mRID; revisions of the same message share it. */
    val id: String,
    val revision: Int,
    /** A77 (production unit) or A80 (generation unit). */
    val documentType: String,
    /** A05 active, A09 cancelled, A13 withdrawn. */
    val status: String?,
    val unit: String,
    /** The plant (production unit) when the message is about one of its generation units. */
    val plant: String?,
    val psrType: String?,
    val installedMw: Double?,
    /** A53 planned maintenance, A54 unplanned outage. */
    val businessType: String?,
    val start: Instant,
    val end: Instant,
    val periods: List<AvailablePeriod>,
    val reasonCode: String?,
    val reasonText: String?,
    val created: Instant?,
) {
    val planned: Boolean get() = businessType != "A54"
    val withdrawn: Boolean get() = status == "A09" || status == "A13"

    fun availableAt(t: Instant): Double? =
        if (t < start || t >= end) null else periods.firstOrNull { t >= it.start && t < it.end }?.availableMw

    /** MW out of service at [t]: installed minus available, or null outside the event or without a nominal size. */
    fun unavailableAt(t: Instant): Double? {
        val installed = installedMw ?: return null
        val available = availableAt(t) ?: return null
        return (installed - available).coerceAtLeast(0.0)
    }

    fun maxUnavailableMw(): Double? {
        val installed = installedMw ?: return null
        val minAvailable = periods.minOfOrNull { it.availableMw } ?: return null
        return (installed - minAvailable).coerceAtLeast(0.0)
    }

    fun activeAt(t: Instant): Boolean = t >= start && t < end
}

object OutageParser {
    /**
     * An answer is a ZIP of Unavailability_MarketDocument XML files, a single XML document,
     * or an Acknowledgement (no data / error). Returns the documents' XML texts.
     */
    fun documents(body: ByteArray): List<String> {
        if (body.size >= 2 && body[0] == 'P'.code.toByte() && body[1] == 'K'.code.toByte()) {
            val out = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(body)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) out += String(zip.readBytes(), Charsets.UTF_8)
                }
            }
            return out
        }
        return listOf(String(body, Charsets.UTF_8))
    }

    /** One Unavailability_MarketDocument; null for an Acknowledgement or a document without a unit. */
    fun parse(xml: String): List<Outage> {
        val root = parseEntsoeXml(xml).documentElement
        if (!root.tagName.endsWith("Unavailability_MarketDocument")) return emptyList()
        val id = root.childText("mRID") ?: return emptyList()
        val revision = root.childText("revisionNumber")?.toIntOrNull() ?: 1
        val type = root.childText("type") ?: ""
        val status = root.childElements("docStatus").firstOrNull()?.childText("value")
        val created = root.childText("createdDateTime")?.let { runCatching { Instant.parse(normalise(it)) }.getOrNull() }
        val reason = root.childElements("Reason").firstOrNull()
        val docInterval = root.childElements("unavailability_Time_Period.timeInterval").firstOrNull()
        val docStart = docInterval?.childText("start")?.let { Instant.parse(normalise(it)) }
        val docEnd = docInterval?.childText("end")?.let { Instant.parse(normalise(it)) }

        return root.childElements("TimeSeries").mapIndexedNotNull { i, series ->
            val unitName = series.childText("production_RegisteredResource.pSRType.powerSystemResources.name")
            val plantName = series.childText("production_RegisteredResource.name")
            val unit = unitName ?: plantName ?: return@mapIndexedNotNull null
            val start = seriesTime(series, "start") ?: docStart ?: return@mapIndexedNotNull null
            val end = seriesTime(series, "end") ?: docEnd ?: return@mapIndexedNotNull null
            val seriesReason = series.childElements("Reason").firstOrNull() ?: reason
            Outage(
                id = if (i == 0) id else "$id/${i + 1}",
                revision = revision,
                documentType = type,
                status = status,
                unit = unit,
                plant = plantName?.takeIf { unitName != null && !it.equals(unitName, ignoreCase = true) },
                psrType = series.childText("production_RegisteredResource.pSRType.psrType"),
                installedMw = series.childText("production_RegisteredResource.pSRType.powerSystemResources.nominalP")?.toDoubleOrNull(),
                businessType = series.childText("businessType"),
                start = start,
                end = end,
                periods = periods(series),
                reasonCode = seriesReason?.childText("code"),
                reasonText = seriesReason?.childText("text")?.takeIf { it.isNotBlank() }?.take(300),
                created = created,
            )
        }
    }

    internal fun seriesTime(series: Element, which: String): Instant? {
        val date = series.childText("${which}_DateAndOrTime.date") ?: return null
        val time = series.childText("${which}_DateAndOrTime.time") ?: "00:00:00Z"
        return runCatching { Instant.parse(normalise("${date}T$time")) }.getOrNull()
    }

    /**
     * Available capacity as steps: each Point holds from its position until the next Point
     * (curve A03) or for one resolution step (A01), never past the period end.
     */
    internal fun periods(series: Element): List<AvailablePeriod> {
        val out = mutableListOf<AvailablePeriod>()
        val stepwise = series.childText("curveType") != "A01"
        for (period in series.childElements("Available_Period")) {
            val interval = period.childElements("timeInterval").firstOrNull() ?: continue
            val pStart = Instant.parse(normalise(interval.childText("start") ?: continue))
            val pEnd = Instant.parse(normalise(interval.childText("end") ?: continue))
            val step = runCatching { Duration.parse(period.childText("resolution")) }.getOrNull() ?: Duration.between(pStart, pEnd)
            val points = period.childElements("Point").mapNotNull { p ->
                val pos = p.childText("position")?.toIntOrNull() ?: return@mapNotNull null
                val q = p.childText("quantity")?.toDoubleOrNull() ?: return@mapNotNull null
                pos to q
            }.sortedBy { it.first }
            for ((k, point) in points.withIndex()) {
                val s = pStart.plus(step.multipliedBy((point.first - 1).toLong()))
                val e = if (stepwise) {
                    points.getOrNull(k + 1)?.let { pStart.plus(step.multipliedBy((it.first - 1).toLong())) } ?: pEnd
                } else {
                    minOf(s.plus(step), pEnd)
                }
                if (s < e) out += AvailablePeriod(s, minOf(e, pEnd), point.second)
            }
        }
        return out
    }

    /** Keeps the newest revision of each message and drops cancelled or withdrawn ones. */
    fun latest(outages: List<Outage>): List<Outage> =
        outages.groupBy { it.id }.values
            .map { revs -> revs.maxWith(compareBy<Outage> { it.revision }.thenBy { it.created }) }
            .filterNot { it.withdrawn }
}

class EntsoeOutageClient(
    private val http: HttpClient,
    private val baseUrl: String,
    private val token: String,
    private val area: String = EntsoePriceSource.FINLAND_AREA,
) {
    @Volatile var lastNote: String? = null
        private set

    /** Production (A77) and generation (A80) unit outages overlapping [from, to). */
    suspend fun fetch(from: Instant, to: Instant): List<Outage> {
        val notes = mutableListOf<String>()
        val all = mutableListOf<Outage>()
        for (type in DOCUMENT_TYPES) {
            var offset = 0
            var docs = 0
            while (offset <= MAX_OFFSET) {
                val response = http.get(baseUrl) {
                    parameter("documentType", type)
                    parameter("BiddingZone_Domain", area)
                    parameter("periodStart", EntsoePriceSource.PERIOD_FORMAT.format(from))
                    parameter("periodEnd", EntsoePriceSource.PERIOD_FORMAT.format(to))
                    if (offset > 0) parameter("offset", offset)
                    parameter("securityToken", token)
                }
                val body = response.bodyAsBytes()
                val texts = OutageParser.documents(body)
                val ack = texts.singleOrNull()?.takeIf { it.contains("Acknowledgement_MarketDocument") }
                if (ack != null) {
                    if (docs == 0) notes += "$type: ${EntsoeUnitClient.ackReason(ack)}"
                    break
                }
                if (response.status.value !in 200..299) throw IllegalStateException("ENTSO-E answered HTTP ${response.status.value} for $type")
                texts.forEach { all += OutageParser.parse(it) }
                docs += texts.size
                if (texts.size < PAGE_SIZE) break
                offset += PAGE_SIZE
            }
            if (docs > 0) notes += "$type: $docs documents"
        }
        lastNote = notes.joinToString("; ")
        return all
    }

    companion object {
        val DOCUMENT_TYPES = listOf("A77", "A80")
        /** ENTSO-E answers at most 200 documents a call; page with offset. */
        const val PAGE_SIZE = 200
        private const val MAX_OFFSET = 4_800
    }
}

/**
 * Every [interval], fetches outages from a day ago to [ahead] and keeps them in memory
 * (they are fetched again right after a restart). Served by `/outages` and summed in `/snapshot`.
 */
class OutagePoller(
    private val fetch: suspend (Instant, Instant) -> List<Outage>,
    private val clock: Clock,
    private val interval: Duration = Duration.ofMinutes(15),
    private val ahead: Duration = Duration.ofDays(30),
    val note: () -> String? = { null },
    /** Transmission outages on Finland's borders (A78); null to skip them. */
    private val fetchTransmission: (suspend (Instant, Instant) -> List<TransmissionOutage>)? = null,
    val transmissionNote: () -> String? = { null },
) {
    private val log = LoggerFactory.getLogger(OutagePoller::class.java)

    @Volatile var outages: List<Outage> = emptyList()
        private set
    @Volatile var lastSuccess: Instant? = null
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var transmission: List<TransmissionOutage> = emptyList()
        private set
    @Volatile var transmissionLastSuccess: Instant? = null
        private set
    @Volatile var transmissionLastError: String? = null
        private set

    suspend fun run() {
        while (coroutineContext.isActive) {
            pollOnce()
            delay(interval.toMillis())
        }
    }

    suspend fun pollOnce() {
        val now = clock.instant().truncatedTo(ChronoUnit.HOURS)
        try {
            val fetched = fetch(now.minus(Duration.ofDays(1)), now.plus(ahead))
            outages = OutageParser.latest(fetched).sortedBy { it.start }
            lastSuccess = clock.instant()
            lastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: e::class.simpleName
            log.warn("ENTSO-E outage fetch failed: {}", e.message)
        }
        val tf = fetchTransmission ?: return
        try {
            transmission = TransmissionParser.latest(tf(now.minus(Duration.ofDays(1)), now.plus(ahead)))
                .filter { FinnishBorders.border(it.fromArea, it.toArea) != null }
                .sortedBy { it.start }
            transmissionLastSuccess = clock.instant()
            transmissionLastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            transmissionLastError = e.message ?: e::class.simpleName
            log.warn("ENTSO-E transmission outage fetch failed: {}", e.message)
        }
    }

    /** Transmission outages that have not ended, starting before now + [within]. */
    fun currentTransmission(now: Instant, within: Duration = ahead): List<TransmissionOutage> =
        transmission.filter { it.end > now && it.start < now.plus(within) }

    /** Outages that have not ended, starting before now + [within]. */
    fun current(now: Instant, within: Duration = ahead): List<Outage> =
        outages.filter { it.end > now && it.start < now.plus(within) }
}

/** The fuel name the apps show, from ENTSO-E's psrType codes. */
fun fuelOf(psrType: String?): String = when (psrType) {
    "B14" -> "nuclear"
    "B10", "B11", "B12" -> "hydro"
    "B16" -> "solar"
    "B18", "B19" -> "wind"
    "B01", "B17" -> "biomass"
    "B02", "B05" -> "coal"
    "B04" -> "gas"
    "B06" -> "oil"
    "B07" -> "peat"
    "B25" -> "storage"
    else -> "other"
}

object OutageJson {
    /** Unplanned outages at least this big raise an alert in the apps. */
    const val ALERT_MW = 300.0

    fun outage(o: Outage, now: Instant): JsonObject = buildJsonObject {
        put("id", o.id)
        put("unit", o.unit)
        put("plant", o.plant)
        put("fuel", fuelOf(o.psrType))
        put("installedMw", o.installedMw)
        put("unavailableMw", o.unavailableAt(now))
        put("maxUnavailableMw", o.maxUnavailableMw())
        put("planned", o.planned)
        put("active", o.activeAt(now))
        put("start", o.start.toString())
        put("end", o.end.toString())
        put("reason", o.reasonText)
        put("revision", o.revision)
    }

    /** The `/snapshot` block: what is out right now. */
    fun summary(poller: OutagePoller, now: Instant): JsonObject {
        val active = poller.current(now, Duration.ZERO).filter { it.activeAt(now) }
        val mw = active.mapNotNull { it.unavailableAt(now) }
        val unplanned = active.filter { !it.planned }
        return buildJsonObject {
            put("unavailableMw", mw.sum())
            put("unplannedMw", unplanned.mapNotNull { it.unavailableAt(now) }.sum())
            put("count", active.size)
            put("updated", poller.lastSuccess?.toString())
            putJsonArray("active") {
                active.sortedByDescending { it.unavailableAt(now) ?: 0.0 }.forEach { add(outage(it, now)) }
            }
            // Border transmission outages in force now; absent when not fetched.
            if (poller.transmissionLastSuccess != null) putJsonArray("transmission") {
                TransmissionJson.sorted(poller.currentTransmission(now, Duration.ZERO).filter { it.activeAt(now) }, now)
                    .forEach { add(TransmissionJson.outage(it, now)) }
            }
        }
    }

    /** `/outages`: active ones and those starting within [days] days, active first by size. */
    fun list(poller: OutagePoller, now: Instant, days: Long): JsonObject {
        val items = poller.current(now, Duration.ofDays(days))
            .sortedWith(compareByDescending<Outage> { it.activeAt(now) }.thenBy { if (it.activeAt(now)) -(it.unavailableAt(now) ?: 0.0) else 0.0 }.thenBy { it.start })
        return buildJsonObject {
            put("generatedAt", now.toString())
            put("updated", poller.lastSuccess?.toString())
            put("days", days)
            put("alertMw", ALERT_MW)
            put("source", "ENTSO-E Transparency Platform (REMIT unavailability of production and generation units)")
            putJsonArray("outages") { items.forEach { add(outage(it, now)) } }
            put("transmissionUpdated", poller.transmissionLastSuccess?.toString())
            putJsonArray("transmission") {
                TransmissionJson.sorted(poller.currentTransmission(now, Duration.ofDays(days)), now).forEach { add(TransmissionJson.outage(it, now)) }
            }
        }
    }
}
