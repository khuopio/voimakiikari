package fi.voimakiikari.server

import fi.voimakiikari.registry.Category
import fi.voimakiikari.registry.Dataset
import fi.voimakiikari.registry.Kind
import fi.voimakiikari.registry.Registry
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

private val flowSign: Map<Int, Int> = Registry.borders.associate { it.flowDatasetId to it.sign }

/** Applies the registry's sign so every flow reads positive = export from Finland. */
internal fun signed(datasetId: Int, value: Double) = value * (flowSign[datasetId] ?: 1)

/**
 * Builds `/snapshot`: the latest value of everything, in the shape from the spec's
 * "Data model" section. Every value carries its own timestamp so the app can grey
 * out stale ones: production and border entries have `t`, and top-level numbers
 * have theirs in `timestamps`.
 */
class SnapshotBuilder(private val store: Store, private val clock: Clock) {

    fun build(): JsonObject {
        val now = clock.instant()
        fun latest(key: String): Point? {
            val ds = Registry.dataset(key) ?: return null
            return when (ds.kind) {
                Kind.MEASURED -> store.latestSample(ds.id)?.let { Point(it.start, signed(ds.id, it.value)) }
                Kind.FORECAST -> store.forecastAt(ds.id, now, ds.periodMin)
            }
        }

        // Activated mFRR balancing regulation: scheduled plus any direct activation in the same
        // quarter hour, both as positive MW (Fingrid publishes downward values as negative).
        fun regulation(scheduled: String, direct: String): Point? {
            val sa = latest(scheduled) ?: return null
            val da = latest(direct)?.takeIf { it.start == sa.start }
            return Point(sa.start, abs(sa.value) + abs(da?.value ?: 0.0))
        }

        val scalars = linkedMapOf(
            "consumptionMw" to latest("sys.consumption"),
            "productionMw" to latest("sys.production"),
            "netImportMw" to latest("sys.netImport"),
            "frequencyHz" to latest("sys.frequency"),
            "surplusMw" to latest("sys.surplus"),
            "co2Consumed" to latest("sys.co2Consumed"),
            "co2Produced" to latest("sys.co2Produced"),
            "boilersMw" to latest("sys.boilers"),
            "batteryMw" to latest("sys.battery"),
            "batteryDischargeMw" to latest("sys.batteryDischarge"),
            "batteryCapacityMw" to latest("cap.battery"),
            "windCapacityMw" to latest("cap.wind"),
            "kineticEnergyGws" to latest("sys.kineticEnergy"),
            "regulationUpMw" to regulation("reg.upSA", "reg.upDA"),
            "regulationDownMw" to regulation("reg.downSA", "reg.downDA"),
            "temperatureOulu" to latest("temp.oulu"),
            "temperatureRovaniemi" to latest("temp.rovaniemi"),
        )
        val state = latest("sys.gridState")
        val tier1Times = Registry.datasets.filter { it.tier.ordinal == 0 }
            .mapNotNull { store.latestSample(it.id)?.start }

        return buildJsonObject {
            put("time", tier1Times.maxOrNull()?.toString())
            put("generatedAt", now.toString())
            put("gridState", Registry.gridState(state?.value?.toInt()))
            for ((name, p) in scalars) put(name, p?.value)
            putJsonObject("timestamps") {
                put("gridState", state?.start?.toString())
                for ((name, p) in scalars) put(name, p?.start?.toString())
            }
            putJsonObject("production") {
                for (type in Registry.productionTypes) {
                    val ds = Registry.dataset(type.datasetId) ?: continue
                    val p = latest(ds.key)
                    putJsonObject(type.key) {
                        put("mw", p?.value)
                        put("t", p?.start?.toString())
                        if (type.isForecast) put("estimate", true)
                    }
                }
            }
            // Individual reactors: Olkiluoto from tvo.fi (minutes old), Loviisa from ENTSO-E (hourly, about an hour late).
            putJsonObject("nuclearUnits") {
                for (ds in ExtraSeries.datasets.filter { it.key.startsWith("nuclear.") }) {
                    val p = store.latestSample(ds.id)
                    putJsonObject(ds.key.removePrefix("nuclear.")) {
                        put("mw", p?.value)
                        put("t", p?.start?.toString())
                    }
                }
            }
            putJsonObject("borders") {
                for (border in Registry.borders) {
                    val flow = store.latestSample(border.flowDatasetId)
                    putJsonObject(border.code) {
                        put("link", border.linkType.json)
                        put("mw", flow?.let { signed(border.flowDatasetId, it.value) })
                        put("t", flow?.start?.toString())
                        if (border.exportCapId != null || border.importCapId != null) {
                            val exp = border.exportCapId?.let { store.forecastAt(it, now, 15) }
                            val imp = border.importCapId?.let { store.forecastAt(it, now, 15) }
                            put("exportCapMw", exp?.value)
                            put("importCapMw", imp?.value)
                            put("capT", (exp ?: imp)?.start?.toString())
                        }
                    }
                }
            }
            putJsonObject("prices") {
                val dayAhead = store.priceAt(PriceType.DAY_AHEAD, now)
                put("dayAheadEurMwh", dayAhead?.eurMwh)
                put("dayAheadT", dayAhead?.start?.toString())
                for (key in listOf("price.imbalance420", "price.imbalance421")) {
                    val ds = Registry.dataset(key)!!
                    val p = latest(key)
                    putJsonObject("imbalance${ds.id}") {
                        put("eurMwh", p?.value)
                        put("t", p?.start?.toString())
                    }
                }
            }
            put("source", "Fingrid (CC BY 4.0), ENTSO-E")
        }
    }
}

/** Errors in a `/history` request, answered with HTTP 400. */
class BadRequestException(message: String) : Exception(message)

/**
 * Builds `/history`. Query parameters:
 * - `series`: comma-separated registry keys or Fingrid IDs (`flow.SE1,flow.SE3` or `87,89`), at most 40.
 *   `price.dayAhead` selects the ENTSO-E day-ahead price, `nuclear.OL1`…`nuclear.OL3` the Olkiluoto units (tvo.fi) and `nuclear.LO1`, `nuclear.LO2` the Loviisa units (ENTSO-E).
 * - `range`: `6h`, `24h`, `48h`, `7d` or `30d` (default `24h`), or `from` and `to` as ISO-8601 instants.
 * - `resolution`: `full`, `15m` or `auto` (default). `auto` is full within the last 48 h and 15-minute beyond.
 *   `full` goes back 7 days, with 15-minute averages before that; past 48 h it takes at most 10 series.
 *
 * Each series is columnar to keep the payload small: `t` holds epoch seconds of period starts, `v` the values.
 */
class HistoryBuilder(private val store: Store, private val clock: Clock) {

    fun build(params: Map<String, String?>): JsonObject {
        val now = clock.instant()
        val keys = params["series"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: throw BadRequestException("series is required, for example series=flow.SE1,flow.SE3")
        if (keys.size > 40) throw BadRequestException("at most 40 series per request")

        val (from, to) = timeRange(params, now)
        val resolution = when (val r = params["resolution"] ?: "auto") {
            "full", "15m" -> r
            "auto" -> if (!from.isBefore(now.minus(Poller.RETENTION))) "full" else "15m"
            else -> throw BadRequestException("resolution must be full, 15m or auto")
        }
        // Long spans of every reading are big, so few series at a time.
        if (resolution == "full" && from.isBefore(now.minus(Poller.RETENTION)) && keys.size > MAX_LONG_FULL_SERIES) {
            throw BadRequestException("at most $MAX_LONG_FULL_SERIES series per request with resolution=full beyond 48 h")
        }

        return buildJsonObject {
            put("from", from.toString())
            put("to", to.toString())
            put("resolution", resolution)
            putJsonObject("series") {
                for (key in keys) {
                    if (key == DAY_AHEAD_KEY) {
                        putJsonObject(key) { dayAhead(from, to) }
                        continue
                    }
                    val ds = (key.toIntOrNull()?.let { Registry.dataset(it) ?: ExtraSeries.dataset(it) }
                        ?: Registry.dataset(key) ?: ExtraSeries.dataset(key))
                        ?: throw BadRequestException("unknown series: $key")
                    putJsonObject(key) { series(ds, from, to, resolution) }
                }
            }
            put("source", "Fingrid (CC BY 4.0), ENTSO-E")
        }
    }

    private fun JsonObjectBuilder.series(ds: Dataset, from: Instant, to: Instant, resolution: String) {
        val points = when {
            ds.kind == Kind.FORECAST -> store.forecasts(ds.id, from, to)
            resolution == "15m" -> store.samples15m(ds.id, from, to)
            else -> store.samplesFull(ds.id, from, to)
        }
        val adjust = ds.category == Category.BORDER_FLOW
        put("id", ds.id)
        put("key", ds.key)
        put("unit", ds.unit)
        put("kind", ds.kind.name.lowercase())
        putJsonArray("t") { points.forEach { add(JsonPrimitive(it.start.epochSecond)) } }
        putJsonArray("v") { points.forEach { add(JsonPrimitive(if (adjust) signed(ds.id, it.value) else it.value)) } }
    }

    private fun JsonObjectBuilder.dayAhead(from: Instant, to: Instant) {
        val prices = store.prices(PriceType.DAY_AHEAD, from, to)
        put("unit", "EUR/MWh")
        put("kind", "price")
        put("t", buildJsonArray { prices.forEach { add(JsonPrimitive(it.start.epochSecond)) } })
        put("v", buildJsonArray { prices.forEach { add(JsonPrimitive(it.eurMwh)) } })
    }

    private fun timeRange(params: Map<String, String?>, now: Instant): Pair<Instant, Instant> {
        val from = params["from"]
        val to = params["to"]
        val result = if (from != null || to != null) {
            val f = from?.let { parseInstant(it, "from") } ?: throw BadRequestException("from is required with to")
            val t = to?.let { parseInstant(it, "to") } ?: now
            f to t
        } else {
            val range = RANGES[params["range"] ?: "24h"]
                ?: throw BadRequestException("range must be one of ${RANGES.keys.joinToString()}")
            now.minus(range) to now.plus(Poller.FORECAST_HORIZON)
        }
        if (!result.first.isBefore(result.second)) throw BadRequestException("from must be before to")
        if (Duration.between(result.first, result.second) > MAX_SPAN) throw BadRequestException("at most 32 days per request")
        return result
    }

    private fun parseInstant(s: String, name: String): Instant =
        runCatching { Instant.parse(s) }.getOrElse { throw BadRequestException("$name must be an ISO-8601 instant such as 2026-12-05T00:00:00Z") }

    companion object {
        const val DAY_AHEAD_KEY = "price.dayAhead"
        val RANGES: Map<String, Duration> = linkedMapOf(
            "6h" to Duration.ofHours(6),
            "24h" to Duration.ofHours(24),
            "48h" to Duration.ofHours(48),
            "7d" to Duration.ofDays(7),
            "30d" to Duration.ofDays(30),
        )
        const val MAX_LONG_FULL_SERIES = 10
        private val MAX_SPAN: Duration = Duration.ofDays(32)
    }
}
