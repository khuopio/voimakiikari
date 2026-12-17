package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.registry.Border
import fi.voimakiikari.registry.Registry
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/** A value counts as stale once it is older than this many polling intervals. */
const val STALE_INTERVALS = 3L

/** Flows smaller than this (in MW) are treated as zero. */
const val ZERO_FLOW_MW = 0.5

fun parseInstant(text: String?): Instant? =
    text?.let { runCatching { Instant.parse(it) }.getOrNull() }

/**
 * True when a value whose period started at [start] is older than three polling intervals
 * of its dataset. Age is counted from the end of the value's period, because Fingrid labels
 * each value with the start of the period it covers. A missing time is not stale: the value
 * is simply missing.
 */
fun isStale(datasetId: Int, start: Instant?, now: Instant): Boolean {
    if (start == null) return false
    val ds = Registry.dataset(datasetId) ?: return false
    val periodEnd = start.plus(Duration.ofMinutes(ds.periodMin.toLong()))
    val limit = Duration.ofMinutes(ds.tier.intervalMinutes * STALE_INTERVALS)
    return Duration.between(periodEnd, now) > limit
}

/**
 * Borders the app shows. Russia (flow 195) is left out: it has carried no power since 2022
 * (Kauto, 2026-12-17). The server still collects it.
 */
val appBorders: List<Border> = Registry.borders.filter { it.code != "RU" }

enum class FlowDirection { EXPORT, IMPORT, NONE }

fun direction(mw: Double?): FlowDirection = when {
    mw == null || abs(mw) < ZERO_FLOW_MW -> FlowDirection.NONE
    mw > 0 -> FlowDirection.EXPORT
    else -> FlowDirection.IMPORT
}

data class BorderState(
    val border: Border,
    /** Positive = export from Finland (for Åland: from Åland to Sweden). */
    val mw: Double?,
    val time: Instant?,
    val stale: Boolean,
    val exportCapMw: Double?,
    val importCapMw: Double?,
    val capStale: Boolean,
) {
    val direction: FlowDirection get() = direction(mw)
    val hasCapacity: Boolean get() = border.exportCapId != null || border.importCapId != null

    /**
     * Share (0–1) of the link's size that the flow uses, or null. Fingrid's intraday capacity is
     * not used here: it is only what is left for intraday trade, so the flow often exceeds it.
     */
    val linkUse: Double?
        get() {
            val link = border.linkMw ?: return null
            val flow = mw ?: return null
            if (link <= 0) return null
            return (abs(flow) / link).coerceIn(0.0, 1.0)
        }
}

fun borderStates(snapshot: Snapshot?, now: Instant): List<BorderState> =
    appBorders.map { border ->
        val value = snapshot?.borders?.get(border.code)
        val t = parseInstant(value?.t)
        val capT = parseInstant(value?.capT)
        BorderState(
            border = border,
            mw = value?.mw,
            time = t,
            stale = isStale(border.flowDatasetId, t, now),
            // Fingrid publishes some directions as negative numbers (EE export is -1016 MW).
            exportCapMw = value?.exportCapMw?.let(::abs),
            importCapMw = value?.importCapMw?.let(::abs),
            capStale = border.exportCapId?.let { isStale(it, capT, now) } ?: false,
        )
    }

data class NetPosition(
    /** Sum of the border flows to and from mainland Finland, positive = net export. */
    val mw: Double,
    /** Net import or export as a share of consumption, in percent, when consumption is known. */
    val shareOfConsumptionPct: Double?,
    val stale: Boolean,
) {
    val direction: FlowDirection get() = direction(mw)
}

/**
 * Net position from the border flows themselves, whose sign convention is verified, rather than
 * from dataset 194. The Åland cable is left out: it runs between Åland and Sweden, not across
 * Finland's border.
 */
fun netPosition(states: List<BorderState>, consumptionMw: Double?): NetPosition? {
    val counted = states.filter { it.border.code != "AX_SE" && it.mw != null }
    if (counted.isEmpty()) return null
    val net = counted.sumOf { it.mw!! }
    val share = consumptionMw?.takeIf { it > 0 }?.let { abs(net) / it * 100 }
    return NetPosition(net, share, counted.any { it.stale })
}

/**
 * Borders that have read zero for the whole of the last 24 hours, and still do. They are
 * collapsed into one "no flow" row. Without 24 h of history no border is called quiet.
 */
fun quietBorders(states: List<BorderState>, history24h: History?): Set<String> {
    if (history24h == null) return emptySet()
    return states.filter { state ->
        val series = history24h.series["flow.${state.border.code}"] ?: return@filter false
        val values = series.v.filterNotNull()
        values.isNotEmpty() &&
            values.all { abs(it) < ZERO_FLOW_MW } &&
            state.direction == FlowDirection.NONE
    }.map { it.border.code }.toSet()
}

/** One border's line on the history chart. */
data class ChartSeries(val code: String, val times: LongArray, val values: List<Double?>)

fun chartSeries(history: History?): List<ChartSeries> {
    if (history == null) return emptyList()
    return appBorders.mapNotNull { border ->
        val s = history.series["flow.${border.code}"] ?: return@mapNotNull null
        val n = minOf(s.t.size, s.v.size)
        if (n == 0) return@mapNotNull null
        ChartSeries(border.code, s.t.take(n).toLongArray(), s.v.take(n))
    }
}
