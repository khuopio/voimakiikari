package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.Snapshot
import java.time.Duration
import java.time.Instant

/**
 * Finland's reactors. Olkiluoto comes from TVO's website every few minutes; Loviisa from
 * ENTSO-E, hourly and about an hour late, so its values are older without being stale.
 * Same list and rules as the web app's lib/production.ts.
 */
data class Reactor(
    val code: String,
    val name: String,
    val periodMin: Long,
    val pollMin: Long,
    /** Line colour in the reactor chart, as on the web. */
    val color: String,
) {
    /** The server's `/history` key. */
    val seriesKey: String get() = "nuclear.$code"
}

val REACTORS: List<Reactor> = listOf(
    Reactor("OL1", "Olkiluoto 1", 1, 5, "#F9A825"),
    Reactor("OL2", "Olkiluoto 2", 1, 5, "#EF6C00"),
    Reactor("OL3", "Olkiluoto 3", 1, 5, "#C62828"),
    Reactor("LO1", "Loviisa 1", 60, 60, "#1E88E5"),
    Reactor("LO2", "Loviisa 2", 60, 60, "#6A1B9A"),
)

data class ReactorRow(
    val reactor: Reactor,
    val mw: Double?,
    val time: Instant?,
    val stale: Boolean,
    /** The last 24 h. */
    val sparkline: Points,
)

/**
 * One row per reactor in plant order. A reactor the server has never had a value for is left
 * out (ENTSO-E publishes no per-unit data for Finland, so Loviisa stays empty for now).
 */
fun reactorRows(snapshot: Snapshot?, history24h: History?, now: Instant): List<ReactorRow> {
    val units = snapshot?.nuclearUnits ?: return emptyList()
    return REACTORS.filter { units[it.code]?.let { v -> v.mw != null || v.t != null } == true }.map { reactor ->
        val value = units[reactor.code]
        val time = parseInstant(value?.t)
        val stale = time != null && Duration.between(
            time.plus(Duration.ofMinutes(reactor.periodMin)),
            now,
        ) > Duration.ofMinutes(reactor.pollMin * STALE_INTERVALS)
        ReactorRow(reactor, value?.mw, time, stale, history24h.points(reactor.seriesKey).since(now.epochSecond - 24 * 3600))
    }
}
