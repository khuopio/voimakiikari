package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** Scheduled net export of one link out of the Nordic area, before and after a market period change. */
data class LinkSchedule(val name: String, val beforeMw: Double, val afterMw: Double) {
    val change: Double get() = afterMw - beforeMw
}

/**
 * How the schedules of the links out of the Nordic area changed at [at].
 * [rank] of [of] is where the size of the net change falls among the quarter-hour changes of the
 * 24 hours around it, 1 being the biggest: big changes at every quarter would explain nothing.
 */
data class ScheduleFindings(
    val at: Instant,
    val links: List<LinkSchedule>,
    /** Links without a schedule in the answers, left out of the sum. */
    val missing: List<String>,
    val rank: Int?,
    val of: Int?,
    val queries: Int,
    val failed: Int,
    val lastError: String?,
) {
    val netChangeMw: Double? = if (links.isEmpty()) null else links.sumOf { it.change }

    fun json(now: Instant): JsonObject = buildJsonObject {
        put("checkedAt", now.toString())
        put("at", at.toString())
        put("netChangeMw", netChangeMw?.roundToInt())
        put("rank", rank)
        put("of", of)
        putJsonArray("links") {
            links.sortedByDescending { abs(it.change) }.forEach {
                addJsonObject {
                    put("name", it.name)
                    put("beforeMw", it.beforeMw.roundToInt())
                    put("afterMw", it.afterMw.roundToInt())
                }
            }
        }
        putJsonArray("missing") { missing.forEach { add(it) } }
    }
}

/**
 * Total commercial schedules (ENTSO-E 12.1.F, document type A09, contract type A05) of every link
 * out of the Nordic synchronous area. They tell what the links were meant to do, not what they did.
 */
class NordicScheduleSearch(
    private val schedule: suspend (inArea: String, outArea: String, from: Instant, to: Instant) -> List<MarketStep>,
    private val spacing: Duration = Duration.ofMillis(500),
) {
    /** The schedules around the market period change [at]. */
    suspend fun find(at: Instant): ScheduleFindings {
        val from = at.minus(HALF_DAY)
        val to = at.plus(HALF_DAY)
        // Per link: export and import steps. A direction with no answer stays null.
        val out = mutableMapOf<String, List<MarketStep>>()
        val into = mutableMapOf<String, List<MarketStep>>()
        val queries = LINKS.flatMap { (name, ends) ->
            val (nordic, other) = ends
            listOf(
                EntsoeQuery(name) { out[name] = schedule(other, nordic, from, to) },
                EntsoeQuery(name) { into[name] = schedule(nordic, other, from, to) },
            )
        }
        val result = runQueries(queries, spacing)

        // Net export by quarter hour. One direction is often left out when it is zero, but if the call
        // failed the net is not known.
        val net: Map<String, Map<Instant, Double>> = LINKS.keys.mapNotNull { name ->
            val o = out[name] ?: return@mapNotNull null
            val i = into[name] ?: return@mapNotNull null
            if (o.isEmpty() && i.isEmpty()) return@mapNotNull null
            val export = quarters(o)
            val import = quarters(i)
            name to (export.keys + import.keys).associateWith { (export[it] ?: 0.0) - (import[it] ?: 0.0) }
        }.toMap()

        fun change(q: Instant): List<LinkSchedule> = net.mapNotNull { (name, byQuarter) ->
            LinkSchedule(name, byQuarter[q.minus(QUARTER)] ?: return@mapNotNull null, byQuarter[q] ?: return@mapNotNull null)
        }
        val links = change(at)
        val names = links.map { it.name }.toSet()
        // Only quarters with the same links are comparable.
        val sizes = generateSequence(from.plus(QUARTER)) { it.plus(QUARTER) }.takeWhile { it < to }
            .map { q -> change(q).filter { it.name in names } }
            .filter { it.size == names.size }
            .map { l -> abs(l.sumOf { it.change }) }.toList()
        val mine = abs(links.sumOf { it.change })
        return ScheduleFindings(
            at, links, LINKS.keys.filter { it !in names },
            rank = if (links.isEmpty()) null else sizes.count { it > mine + 0.5 } + 1,
            of = if (links.isEmpty()) null else sizes.size,
            queries = queries.size, failed = result.failed.size, lastError = result.lastError,
        )
    }

    private fun quarters(steps: List<MarketStep>): Map<Instant, Double> = buildMap {
        for (s in steps) {
            var q = s.start
            while (q < s.end) {
                put(q, s.value)
                q = q.plus(QUARTER)
            }
        }
    }

    companion object {
        private val HALF_DAY: Duration = Duration.ofHours(12)
        private val QUARTER: Duration = Duration.ofMinutes(15)

        /** Fenno-Skan runs inside the Nordic area, so it moves no power in or out of it. */
        val LINKS: Map<String, Pair<String, String>> = NordicOutageSearch.LINKS - "FI–SE3"
    }
}

class EntsoeScheduleClient(private val http: HttpClient, private val baseUrl: String, private val token: String) {
    /** Scheduled exchange from [outArea] to [inArea]; empty when ENTSO-E has none. */
    suspend fun fetch(inArea: String, outArea: String, from: Instant, to: Instant): List<MarketStep> {
        val response = http.get(baseUrl) {
            parameter("documentType", "A09")
            parameter("contract_MarketAgreement.Type", "A05")
            parameter("in_Domain", inArea)
            parameter("out_Domain", outArea)
            parameter("periodStart", EntsoePriceSource.PERIOD_FORMAT.format(from))
            parameter("periodEnd", EntsoePriceSource.PERIOD_FORMAT.format(to))
            parameter("securityToken", token)
        }
        val body = response.bodyAsText()
        if (response.status.value !in 200..299) {
            if (body.contains("Acknowledgement_MarketDocument") && body.contains("No matching data")) return emptyList()
            throw IllegalStateException("ENTSO-E answered HTTP ${response.status.value} for A09")
        }
        return EntsoePriceSource.parseSteps(body, "quantity")
    }
}
