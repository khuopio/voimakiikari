package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsBytes
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import java.time.Instant

/**
 * One unavailability message for transmission assets on a Finnish border (ENTSO-E 10.1.A–C,
 * document type A78), as TSOs report them in their UMMs. The quantity is the capacity still
 * available in the [fromArea] → [toArea] direction while the outage lasts.
 */
data class TransmissionOutage(
    val id: String,
    val revision: Int,
    val status: String?,
    /** Bidding zone EICs: power flows from [fromArea] to [toArea]. */
    val fromArea: String?,
    val toArea: String?,
    /** Names of the lines, cables, transformers or substations out. */
    val assets: List<String>,
    /** B21 AC link, B22 DC link, B23 substation, B24 transformer. */
    val assetType: String?,
    /** A53 planned maintenance, A54 unplanned outage. */
    val businessType: String?,
    val start: Instant,
    val end: Instant,
    val periods: List<AvailablePeriod>,
    val reasonText: String?,
    val created: Instant?,
) {
    val planned: Boolean get() = businessType != "A54"
    val withdrawn: Boolean get() = status == "A09" || status == "A13"
    fun activeAt(t: Instant): Boolean = t >= start && t < end
    fun availableAt(t: Instant): Double? =
        if (!activeAt(t)) null else periods.firstOrNull { t >= it.start && t < it.end }?.availableMw
    fun minAvailableMw(): Double? = periods.minOfOrNull { it.availableMw }
}

/** Finland's neighbouring bidding zones, by the border codes the apps use. */
object FinnishBorders {
    const val FI = EntsoePriceSource.FINLAND_AREA
    val neighbours: Map<String, String> = linkedMapOf(
        "SE1" to "10Y1001A1001A44P",
        "SE3" to "10Y1001A1001A46L",
        "EE" to "10Y1001A1001A39I",
        "NO" to "10YNO-4--------9",
    )
    private val byEic = neighbours.entries.associate { (code, eic) -> eic to code }

    /** The border code (SE1, SE3, EE, NO) of a message between Finland and a neighbour; null for anything else. */
    fun border(from: String?, to: String?): String? = when (FI) {
        from -> byEic[to]
        to -> byEic[from]
        else -> null
    }

    /** "export" when the capacity is from Finland outwards, "import" when inwards. */
    fun direction(from: String?): String = if (from == FI) "export" else "import"
}

object TransmissionParser {
    /** One Unavailability_MarketDocument of type A78; one item per TimeSeries (one direction each). */
    fun parse(xml: String): List<TransmissionOutage> {
        val root = parseEntsoeXml(xml).documentElement
        if (!root.tagName.endsWith("Unavailability_MarketDocument")) return emptyList()
        val id = root.childText("mRID") ?: return emptyList()
        val revision = root.childText("revisionNumber")?.toIntOrNull() ?: 1
        val status = root.childElements("docStatus").firstOrNull()?.childText("value")
        val created = root.childText("createdDateTime")?.let { runCatching { Instant.parse(normalise(it)) }.getOrNull() }
        val reason = root.childElements("Reason").firstOrNull()
        val docInterval = root.childElements("unavailability_Time_Period.timeInterval").firstOrNull()
        val docStart = docInterval?.childText("start")?.let { Instant.parse(normalise(it)) }
        val docEnd = docInterval?.childText("end")?.let { Instant.parse(normalise(it)) }

        return root.childElements("TimeSeries").mapIndexedNotNull { i, series ->
            val assets = series.childElements("Asset_RegisteredResource")
            val names = assets.mapNotNull { it.childText("name")?.takeIf(String::isNotBlank) }.distinct()
            val start = OutageParser.seriesTime(series, "start") ?: docStart ?: return@mapIndexedNotNull null
            val end = OutageParser.seriesTime(series, "end") ?: docEnd ?: return@mapIndexedNotNull null
            val seriesReason = series.childElements("Reason").firstOrNull() ?: reason
            TransmissionOutage(
                id = if (i == 0) id else "$id/${i + 1}",
                revision = revision,
                status = status,
                fromArea = series.childText("out_Domain.mRID"),
                toArea = series.childText("in_Domain.mRID"),
                assets = names,
                assetType = assets.firstOrNull()?.childText("asset_PSRType.psrType"),
                businessType = series.childText("businessType"),
                start = start,
                end = end,
                periods = OutageParser.periods(series),
                reasonText = seriesReason?.childText("text")?.takeIf { it.isNotBlank() }?.take(300),
                created = created,
            )
        }
    }

    /** Keeps the newest revision of each message and drops cancelled or withdrawn ones. */
    fun latest(outages: List<TransmissionOutage>): List<TransmissionOutage> =
        outages.groupBy { it.id }.values
            .map { revs -> revs.maxWith(compareBy<TransmissionOutage> { it.revision }.thenBy { it.created }) }
            .filterNot { it.withdrawn }
}

/** Fetches A78 for every Finnish border in both directions. */
class EntsoeTransmissionClient(
    private val http: HttpClient,
    private val baseUrl: String,
    private val token: String,
) {
    @Volatile var lastNote: String? = null
        private set

    suspend fun fetch(from: Instant, to: Instant): List<TransmissionOutage> {
        val all = mutableListOf<TransmissionOutage>()
        var docs = 0
        val acks = mutableListOf<String>()
        for ((code, eic) in FinnishBorders.neighbours) {
            for ((inArea, outArea) in listOf(eic to FinnishBorders.FI, FinnishBorders.FI to eic)) {
                val answer = fetchDirection(inArea, outArea, from, to)
                all += answer.outages
                docs += answer.documents
                answer.ack?.let { acks += "$code ${if (outArea == FinnishBorders.FI) "export" else "import"}: $it" }
            }
        }
        lastNote = (listOf("A78: $docs documents") + acks.take(2)).joinToString("; ")
        return all
    }

    /** [ack] is ENTSO-E's reason when it had nothing for the direction. */
    class Answer(val outages: List<TransmissionOutage>, val documents: Int, val ack: String?)

    /** Messages for one direction, from [outArea] to [inArea], overlapping [from, to). */
    suspend fun fetchDirection(inArea: String, outArea: String, from: Instant, to: Instant): Answer {
        val outages = mutableListOf<TransmissionOutage>()
        var docs = 0
        var offset = 0
        while (offset <= MAX_OFFSET) {
            val response = http.get(baseUrl) {
                parameter("documentType", "A78")
                parameter("In_Domain", inArea)
                parameter("Out_Domain", outArea)
                parameter("periodStart", EntsoePriceSource.PERIOD_FORMAT.format(from))
                parameter("periodEnd", EntsoePriceSource.PERIOD_FORMAT.format(to))
                if (offset > 0) parameter("offset", offset)
                parameter("securityToken", token)
            }
            val texts = OutageParser.documents(response.bodyAsBytes())
            val ack = texts.singleOrNull()?.takeIf { it.contains("Acknowledgement_MarketDocument") }
            if (ack != null) return Answer(outages, docs, EntsoeUnitClient.ackReason(ack).takeIf { offset == 0 })
            if (response.status.value !in 200..299) throw IllegalStateException("ENTSO-E answered HTTP ${response.status.value} for A78 $outArea to $inArea")
            texts.forEach { outages += TransmissionParser.parse(it) }
            docs += texts.size
            if (texts.size < EntsoeOutageClient.PAGE_SIZE) break
            offset += EntsoeOutageClient.PAGE_SIZE
        }
        return Answer(outages, docs, null)
    }

    private companion object {
        const val MAX_OFFSET = 1_000
    }
}

object TransmissionJson {
    fun outage(o: TransmissionOutage, now: Instant): JsonObject = buildJsonObject {
        put("id", o.id)
        put("border", FinnishBorders.border(o.fromArea, o.toArea))
        put("direction", FinnishBorders.direction(o.fromArea))
        putJsonArray("assets") { o.assets.forEach { add(it) } }
        put("assetType", when (o.assetType) {
            "B21" -> "ac"
            "B22" -> "dc"
            "B23" -> "substation"
            "B24" -> "transformer"
            else -> null
        })
        put("availableMw", o.availableAt(now))
        put("minAvailableMw", o.minAvailableMw())
        put("planned", o.planned)
        put("active", o.activeAt(now))
        put("start", o.start.toString())
        put("end", o.end.toString())
        put("reason", o.reasonText)
        put("revision", o.revision)
    }

    /** Border outages first by border, active ones before upcoming, then by start. */
    fun sorted(items: List<TransmissionOutage>, now: Instant): List<TransmissionOutage> =
        items.sortedWith(compareByDescending<TransmissionOutage> { it.activeAt(now) }.thenBy { it.start }.thenBy { FinnishBorders.border(it.fromArea, it.toArea) }.thenBy { FinnishBorders.direction(it.fromArea) })
}
