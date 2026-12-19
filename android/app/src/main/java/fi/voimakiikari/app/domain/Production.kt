package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.registry.ProductionType
import fi.voimakiikari.registry.Registry
import java.time.Instant
import java.time.ZoneId

/** The registry key of each production type's dataset, for `/history`. */
fun ProductionType.seriesKey(): String = Registry.dataset(datasetId)!!.key

val PRODUCTION_HISTORY_KEYS: List<String> get() = Registry.productionTypes.map { it.seriesKey() }

/** Fingrid's wind power forecast (dataset 245); its points reach into the future. */
const val WIND_FORECAST_KEY = "fc.wind"

/** Lowest and highest value of a forecast over the coming hours. */
data class ForecastRange(val minMw: Double, val maxMw: Double)

/** The range of [key] from [now] to [hours] ahead, or null when the forecast does not reach past now. */
fun forecastRange(history: History?, key: String, now: Instant, hours: Long): ForecastRange? {
    val p = history.points(key).since(now.epochSecond)
    val end = now.epochSecond + hours * 3600
    val values = (0 until p.size).filter { p.t[it] <= end }.map { p.v[it] }
    return if (values.isEmpty()) null else ForecastRange(values.min(), values.max())
}

data class ProductionRow(
    val type: ProductionType,
    val mw: Double?,
    val time: Instant?,
    val stale: Boolean,
    /** Share of the sum of all types, in percent. */
    val sharePct: Double?,
    val changeMw: Double?,
    val sparkline: Points,
    val dayMinMw: Double?,
    val dayMaxMw: Double?,
)

data class ProductionSummary(
    val rows: List<ProductionRow>,
    val totalMw: Double?,
    val fossilFreePct: Double?,
    /** Wind output as a share of the wind capacity Fingrid uses in its forecast (dataset 268). */
    val windOfCapacityPct: Double? = null,
)

/**
 * One row per production type, largest first. Shares and the fossil-free share are of the
 * sum of the types shown (solar included as an estimate). Day minimum and maximum cover
 * today in Finnish time; [history24h] supplies them, the change and the 6-hour sparkline.
 */
fun productionSummary(
    snapshot: Snapshot?,
    history24h: History?,
    now: Instant,
    zone: ZoneId = ZoneId.of("Europe/Helsinki"),
): ProductionSummary {
    val midnight = now.atZone(zone).toLocalDate().atStartOfDay(zone).toEpochSecond()
    val sixHoursAgo = now.epochSecond - 6 * 3600
    val values = Registry.productionTypes.associateWith { snapshot?.production?.get(it.key)?.mw }
    val total = values.values.filterNotNull().takeIf { it.isNotEmpty() }?.sum()

    val rows = Registry.productionTypes.map { type ->
        val value = snapshot?.production?.get(type.key)
        val time = parseInstant(value?.t)
        val points = history24h.points(type.seriesKey())
        val today = points.since(midnight)
        ProductionRow(
            type = type,
            mw = value?.mw,
            time = time,
            stale = isStale(type.datasetId, time, now),
            sharePct = value?.mw?.let { mw -> total?.takeIf { it > 0 }?.let { mw / it * 100 } },
            changeMw = if (type.isForecast) null else points.lastChange,
            sparkline = points.since(sixHoursAgo),
            dayMinMw = today.v.minOrNull(),
            dayMaxMw = today.v.maxOrNull(),
        )
    }.sortedByDescending { it.mw ?: -1.0 }

    val fossilFree = values.filterKeys { it.isFossilFree }.values.filterNotNull().sum()
    return ProductionSummary(
        rows = rows,
        totalMw = total,
        fossilFreePct = total?.takeIf { it > 0 }?.let { fossilFree / it * 100 },
        windOfCapacityPct = snapshot?.production?.get("wind")?.mw?.let { wind ->
            snapshot.windCapacityMw?.takeIf { it > 0 }?.let { wind / it * 100 }
        },
    )
}

/**
 * Data for a stacked area chart: for each timestamp, the cumulative top of each layer.
 * Layers are in [keys] order, bottom first. A series with a longer period (solar, 15 min)
 * keeps its last value until its next one; a gap longer than 30 minutes counts as zero.
 */
class Stacked(val times: LongArray, val keys: List<String>, val tops: List<DoubleArray>) {
    val max: Double get() = tops.lastOrNull()?.maxOrNull() ?: 0.0
}

fun stack(history: History?, keys: List<String>, fromEpochSecond: Long): Stacked {
    val series = keys.map { history.points(it).since(fromEpochSecond) }
    val times = series.flatMap { it.t.asIterable() }.toSortedSet().toLongArray()
    val tops = ArrayList<DoubleArray>(keys.size)
    var below = DoubleArray(times.size)
    for (s in series) {
        val top = DoubleArray(times.size) { i ->
            below[i] + (s.valueAt(times[i], maxAgeSeconds = 30 * 60)?.coerceAtLeast(0.0) ?: 0.0)
        }
        tops += top
        below = top
    }
    return Stacked(times, keys, tops)
}
