package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.FlowDirection.NONE
import fi.voimakiikari.registry.Registry
import java.time.Instant

/** A headline number with its age and its change over the last period. */
data class Metric(val mw: Double?, val time: Instant?, val stale: Boolean, val changeMw: Double?)

data class StatusSummary(
    val gridState: String?,
    val gridStateStale: Boolean,
    val consumption: Metric,
    val production: Metric,
    /** Positive = net import into Finland, from the border flows. */
    val netImport: Metric,
)

/** Registry keys the Status screen asks `/history` for. */
val STATUS_HISTORY_KEYS: List<String>
    get() = listOf("sys.consumption", "sys.production") + MAINLAND_FLOW_KEYS + PRODUCTION_HISTORY_KEYS

/** Border flows that cross Finland's own border (the Åland cable does not). */
val MAINLAND_FLOW_KEYS: List<String>
    get() = Registry.borders.filter { it.code != "AX_SE" }.map { "flow.${it.code}" }

private fun metric(key: String, value: Double?, time: Instant?, history: History?, now: Instant): Metric {
    val ds = Registry.dataset(key)
    return Metric(
        mw = value,
        time = time,
        stale = ds != null && isStale(ds.id, time, now),
        changeMw = history.points(key).lastChange,
    )
}

/**
 * Net import over time: minus the sum of the mainland border flows at each timestamp where
 * every flow that has data reports a value. Built from the flows, like the Transfers screen,
 * so both screens agree on sign.
 */
fun netImportSeries(history: History?): Points {
    val flows = MAINLAND_FLOW_KEYS.map { history.points(it) }.filter { it.size > 0 }
    if (flows.isEmpty()) return Points.EMPTY
    val times = flows.maxBy { it.size }.t
    val ts = ArrayList<Long>()
    val vs = ArrayList<Double>()
    for (t in times) {
        var sum = 0.0
        var complete = true
        for (f in flows) {
            val v = f.valueAt(t, maxAgeSeconds = 0)
            if (v == null) {
                complete = false
                break
            }
            sum += v
        }
        if (complete) {
            ts += t
            vs += -sum
        }
    }
    return Points(ts.toLongArray(), vs.toDoubleArray())
}

fun statusSummary(snapshot: Snapshot?, history: History?, now: Instant): StatusSummary {
    val stamps = snapshot?.timestamps.orEmpty()
    val borders = borderStates(snapshot, now)
    val net = netPosition(borders, null)
    val gridTime = parseInstant(stamps["gridState"])
    return StatusSummary(
        gridState = snapshot?.gridState,
        gridStateStale = isStale(Registry.dataset("sys.gridState")!!.id, gridTime, now),
        consumption = metric("sys.consumption", snapshot?.consumptionMw, parseInstant(stamps["consumptionMw"]), history, now),
        production = metric("sys.production", snapshot?.productionMw, parseInstant(stamps["productionMw"]), history, now),
        netImport = Metric(
            mw = net?.mw?.let { if (direction(it) == NONE) 0.0 else -it },
            time = borders.mapNotNull { it.time }.maxOrNull(),
            stale = net?.stale ?: false,
            changeMw = netImportSeries(history).lastChange,
        ),
    )
}
