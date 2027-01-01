package fi.voimakiikari.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** An unplanned outage that began around a frequency event. */
data class NordicOutage(
    /** The bidding zone of a production outage, or the link such as `NO2–DE`. */
    val place: String,
    val name: String,
    /** MW out for production. Null for a link: its message gives the capacity left, not what was lost. */
    val mw: Double?,
    val link: Boolean,
    val start: Instant,
    val reason: String?,
)

data class NordicFindings(val outages: List<NordicOutage>, val queries: Int, val failed: Int, val lastError: String?) {
    fun json(now: Instant): JsonObject = buildJsonObject {
        put("checkedAt", now.toString())
        put("queries", queries)
        put("failed", failed)
        putJsonArray("outages") {
            outages.forEach { o ->
                addJsonObject {
                    put("place", o.place)
                    put("name", o.name)
                    put("mw", o.mw)
                    put("link", o.link)
                    put("start", o.start.toString())
                    put("reason", o.reason)
                }
            }
        }
    }
}

/**
 * Asks ENTSO-E for unplanned outages that began around an event: production in every bidding zone
 * of the Nordic synchronous area, and the DC links from it to other areas and Fenno-Skan.
 */
class NordicOutageSearch(
    private val production: suspend (area: String, from: Instant, to: Instant) -> List<Outage>,
    private val link: suspend (inArea: String, outArea: String, from: Instant, to: Instant) -> List<TransmissionOutage>,
    private val spacing: Duration = Duration.ofMillis(500),
) {
    suspend fun find(event: FrequencyEvent): NordicFindings {
        val at = event.to.start
        val earliest = event.from.start.minus(TOLERANCE)
        val latest = at.plus(TOLERANCE)
        val from = earliest.truncatedTo(ChronoUnit.HOURS)
        val to = latest.truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1))
        fun begins(start: Instant) = start >= earliest && start <= latest

        val found = mutableListOf<NordicOutage>()
        /** One call and what to do with its answer, so that a failed one can be made again. */
        class Query(val name: String, val run: suspend () -> Unit)
        val queries = buildList {
            // Losing production can only pull frequency down.
            if (!event.over) for ((zone, eic) in ZONES) add(Query(zone) {
                OutageParser.latest(production(eic, from, to))
                    .filter { !it.planned && begins(it.start) && (it.maxUnavailableMw() ?: 0.0) >= MIN_MW }
                    .mapTo(found) { NordicOutage(zone, it.unit, it.maxUnavailableMw(), false, it.start, it.reasonText) }
            })
            // Losing a link moves it either way, depending on which way the link was carrying power.
            for ((name, ends) in LINKS) for ((inArea, outArea) in listOf(ends, ends.second to ends.first)) add(Query(name) {
                TransmissionParser.latest(link(inArea, outArea, from, to))
                    .filter { !it.planned && begins(it.start) }
                    .mapTo(found) { NordicOutage(name, it.assets.joinToString().ifEmpty { name }, null, true, it.start, it.reasonText) }
            })
        }

        var lastError: String? = null
        suspend fun failing(ask: List<Query>): List<Query> = ask.filter { q ->
            delay(spacing.toMillis())
            try {
                q.run()
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "${q.name}: ${e.message ?: e::class.simpleName}"
                true
            }
        }
        // ENTSO-E times out now and then, so what failed is asked once more.
        val failed = failing(failing(queries))
        if (failed.isEmpty()) lastError = null

        // The same unit is often reported both as a plant and a unit, and a link once per direction.
        val outages = found.distinctBy { Triple(it.place, if (it.link) it.name else it.mw, it.start) }
            .sortedWith(compareByDescending<NordicOutage> { it.mw ?: 0.0 }.thenBy { it.start })
        return NordicFindings(outages, queries.size, failed.size, lastError)
    }

    companion object {
        /** Reported start times are often rounded. */
        val TOLERANCE: Duration = Duration.ofMinutes(10)
        const val MIN_MW = 100.0

        val ZONES: Map<String, String> = linkedMapOf(
            "FI" to EntsoePriceSource.FINLAND_AREA,
            "SE1" to "10Y1001A1001A44P",
            "SE2" to "10Y1001A1001A45N",
            "SE3" to "10Y1001A1001A46L",
            "SE4" to "10Y1001A1001A47J",
            "NO1" to "10YNO-1--------2",
            "NO2" to "10YNO-2--------T",
            "NO3" to "10YNO-3--------J",
            "NO4" to "10YNO-4--------9",
            "NO5" to "10Y1001A1001A48H",
            "DK2" to "10YDK-2--------M",
        )
        private const val DK1 = "10YDK-1--------W"
        private const val GERMANY = "10Y1001A1001A82H"

        val LINKS: Map<String, Pair<String, String>> = linkedMapOf(
            "FI–EE" to (ZONES.getValue("FI") to "10Y1001A1001A39I"),
            "FI–SE3" to (ZONES.getValue("FI") to ZONES.getValue("SE3")),
            "NO2–DK1" to (ZONES.getValue("NO2") to DK1),
            "NO2–NL" to (ZONES.getValue("NO2") to "10YNL----------L"),
            "NO2–DE" to (ZONES.getValue("NO2") to GERMANY),
            // North Sea Link has a bidding zone code of its own at the Norwegian end.
            "NO2–GB" to ("50Y0JVU59B4JWQCU" to "10YGB----------A"),
            "SE3–DK1" to (ZONES.getValue("SE3") to DK1),
            "SE4–DE" to (ZONES.getValue("SE4") to GERMANY),
            "SE4–PL" to (ZONES.getValue("SE4") to "10YPL-AREA-----S"),
            "SE4–LT" to (ZONES.getValue("SE4") to "10YLT-1001A0008Q"),
            "DK2–DK1" to (ZONES.getValue("DK2") to DK1),
            "DK2–DE" to (ZONES.getValue("DK2") to GERMANY),
        )
    }
}
