package fi.voimakiikari.server

import fi.voimakiikari.registry.Category
import fi.voimakiikari.registry.Dataset
import fi.voimakiikari.registry.Kind
import fi.voimakiikari.registry.Tier
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.coroutineContext

/** Output of one generating unit for one period, as ENTSO-E publishes it. */
data class UnitPoint(val unitName: String, val unitEic: String?, val start: Instant, val mw: Double)

/**
 * Loviisa units 1 and 2 from the ENTSO-E Transparency Platform, "Actual generation
 * per generation unit" (16.1.A, document type A73, process A16, psrType B14 nuclear).
 * Fortum publishes no machine-readable live output, so this is the route.
 *
 * ENTSO-E publishes these hourly (or per quarter hour), up to an hour or so after
 * the period, so they are polled hourly. Values are stored as measured samples at
 * the period start, readable through `/history?series=nuclear.LO1,nuclear.LO2`.
 */
object EntsoeUnitSeries {
    val loviisa1 = dataset(900_011, "nuclear.LO1")
    val loviisa2 = dataset(900_012, "nuclear.LO2")
    val datasets: List<Dataset> = listOf(loviisa1, loviisa2)

    // "Loviisa 1", "LOVIISA_2", or the short "LO1" / "LO 2" (all answers are nuclear units in Finland).
    private val LOVIISA = Regex("""(?:loviisa\D*|\bLO[\s_-]?)([12])\b""", RegexOption.IGNORE_CASE)

    /** The stored series for a unit, matched by the unit name ENTSO-E gives (for example "Loviisa 1"). */
    fun forUnit(name: String): Dataset? = when (LOVIISA.find(name)?.groupValues?.get(1)) {
        "1" -> loviisa1
        "2" -> loviisa2
        else -> null
    }

    private fun dataset(id: Int, key: String) =
        Dataset(id = id, key = key, unit = "MW", periodMin = 60, category = Category.PRODUCTION, tier = Tier.T4, kind = Kind.MEASURED)
}

class EntsoeUnitClient(
    private val http: HttpClient,
    private val baseUrl: String,
    private val token: String,
    private val area: String = EntsoePriceSource.FINLAND_AREA,
) {
    /**
     * The reason text of the last Acknowledgement (ENTSO-E's "no data" or error answer), or
     * a count of what the last data answer held; shown in /health to tell an empty answer
     * from a parsing problem.
     */
    @Volatile var lastNote: String? = null
        private set

    /** Nuclear units' output between [from] and [to]; ENTSO-E answers at most one day per request. */
    suspend fun nuclear(from: Instant, to: Instant): List<UnitPoint> {
        val response = http.get(baseUrl) {
            parameter("documentType", "A73")
            parameter("processType", "A16")
            parameter("psrType", "B14")
            parameter("in_Domain", area)
            parameter("periodStart", EntsoePriceSource.PERIOD_FORMAT.format(from))
            parameter("periodEnd", EntsoePriceSource.PERIOD_FORMAT.format(to))
            parameter("securityToken", token)
        }
        val body = response.bodyAsText()
        if (body.contains("Acknowledgement_MarketDocument")) {
            lastNote = "HTTP ${response.status.value}: ${ackReason(body)}"
            return emptyList()
        }
        if (response.status.value !in 200..299) throw IllegalStateException("ENTSO-E answered HTTP ${response.status.value}")
        val points = parseA73(body)
        lastNote = "${points.size} points, ${Regex("<TimeSeries>").findAll(body).count()} series"
        return points
    }

    companion object {
        /** The `<text>` of an Acknowledgement's Reason, for example "No matching data found…". */
        fun ackReason(xml: String): String =
            Regex("""<text>([^<]*)</text>""").find(xml)?.groupValues?.get(1)?.trim()?.take(300) ?: "acknowledgement without reason"

        /**
         * Parses a GL_MarketDocument with one TimeSeries per unit. The unit is in
         * MktPSRType/PowerSystemResources (mRID = EIC, name). Curve type A03 omits
         * repeated values, so gaps are filled forward to the end of the period.
         */
        fun parseA73(xml: String): List<UnitPoint> {
            val doc = parseEntsoeXml(xml)
            if (doc.documentElement.tagName.endsWith("Acknowledgement_MarketDocument")) return emptyList()
            val out = mutableListOf<UnitPoint>()
            for (series in doc.documentElement.childElements("TimeSeries")) {
                val resource = series.childElements("MktPSRType").firstOrNull()
                    ?.childElements("PowerSystemResources")?.firstOrNull()
                val name = resource?.childText("name") ?: series.childText("registeredResource.name") ?: continue
                val eic = resource?.childText("mRID") ?: series.childText("registeredResource.mRID")
                for (period in series.childElements("Period")) {
                    val interval = period.childElements("timeInterval").firstOrNull() ?: continue
                    val start = Instant.parse(normalise(interval.childText("start") ?: continue))
                    val end = Instant.parse(normalise(interval.childText("end") ?: continue))
                    val step = Duration.parse(period.childText("resolution") ?: continue)
                    val byPosition = period.childElements("Point").mapNotNull { p ->
                        val pos = p.childText("position")?.toIntOrNull() ?: return@mapNotNull null
                        val q = p.childText("quantity")?.toDoubleOrNull() ?: return@mapNotNull null
                        pos to q
                    }.toMap()
                    val slots = (Duration.between(start, end).seconds / step.seconds).toInt()
                    var last: Double? = null
                    for (pos in 1..slots) {
                        val q = byPosition[pos] ?: last ?: continue
                        last = q
                        out += UnitPoint(name, eic, start.plus(step.multipliedBy((pos - 1).toLong())), q)
                    }
                }
            }
            return out
        }
    }
}

/** Every hour, fetches the last two UTC days of nuclear unit output and stores Loviisa 1 and 2. */
class EntsoeUnitPoller(
    private val fetch: suspend (Instant, Instant) -> List<UnitPoint>,
    private val store: Store,
    private val clock: Clock,
    private val interval: Duration = Duration.ofHours(1),
    /** What the source said last, for /health. */
    val note: () -> String? = { null },
) {
    private val log = LoggerFactory.getLogger(EntsoeUnitPoller::class.java)

    @Volatile var lastSuccess: Instant? = null
        private set
    @Volatile var lastError: String? = null
        private set
    /** Unit names in the last answer, so a renamed unit shows up in /health. */
    @Volatile var unitsSeen: List<String> = emptyList()
        private set

    suspend fun run() {
        while (coroutineContext.isActive) {
            pollOnce()
            delay(interval.toMillis())
        }
    }

    suspend fun pollOnce() {
        val today = clock.instant().truncatedTo(ChronoUnit.DAYS)
        try {
            // One day per request: yesterday (fills gaps after a restart or late publication) and today.
            val points = fetch(today.minus(Duration.ofDays(1)), today) + fetch(today, today.plus(Duration.ofDays(1)))
            unitsSeen = points.map { it.unitName }.distinct().sorted()
            for ((ds, pts) in points.groupBy { EntsoeUnitSeries.forUnit(it.unitName) }) {
                if (ds == null) continue
                store.upsertSamples(ds.id, pts.map { Point(it.start, it.mw) })
            }
            if (points.isNotEmpty() && points.none { EntsoeUnitSeries.forUnit(it.unitName) != null }) {
                log.warn("ENTSO-E nuclear units answered without Loviisa; units seen: {}", unitsSeen)
            }
            lastSuccess = clock.instant()
            lastError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: e::class.simpleName
            log.warn("ENTSO-E unit generation fetch failed: {}", e.message)
        }
    }
}

/** Series that are not Fingrid datasets but are served by /history like them. */
object ExtraSeries {
    val datasets: List<Dataset> = TvoSeries.datasets + EntsoeUnitSeries.datasets
    private val byKey = datasets.associateBy { it.key }
    private val byId = datasets.associateBy { it.id }
    fun dataset(key: String): Dataset? = byKey[key]
    fun dataset(id: Int): Dataset? = byId[id]
}
