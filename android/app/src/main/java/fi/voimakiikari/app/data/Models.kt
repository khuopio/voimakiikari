package fi.voimakiikari.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The cache server's `/snapshot` document (see server/README.md). Every field is optional so
 * that a partly filled snapshot, or a newer server with more fields, still parses.
 * Border flows are already positive = export from Finland.
 */
@Serializable
data class Snapshot(
    val time: String? = null,
    val generatedAt: String? = null,
    val gridState: String? = null,
    val consumptionMw: Double? = null,
    val productionMw: Double? = null,
    val netImportMw: Double? = null,
    val frequencyHz: Double? = null,
    val kineticEnergyGws: Double? = null,
    val regulationUpMw: Double? = null,
    val regulationDownMw: Double? = null,
    val boilersMw: Double? = null,
    /** Battery charging power (dataset 399), always positive. */
    val batteryMw: Double? = null,
    /** Battery discharging power (dataset 398), always positive. */
    val batteryDischargeMw: Double? = null,
    val batteryCapacityMw: Double? = null,
    val windCapacityMw: Double? = null,
    val timestamps: Map<String, String?> = emptyMap(),
    val production: Map<String, ProductionValue> = emptyMap(),
    val borders: Map<String, BorderValue> = emptyMap(),
    /** Individual reactors by unit code (OL1–OL3 from TVO, LO1–LO2 from ENTSO-E); absent from older servers. */
    val nuclearUnits: Map<String, ProductionValue>? = null,
    /** Day-ahead (ENTSO-E) and FCR-N balancing energy prices; absent from older servers. */
    val prices: Prices? = null,
    val source: String? = null,
    /** The server's view of its data feeds; absent from servers older than December 2026. */
    val serverStatus: ServerStatus? = null,
)

@Serializable
data class ServerStatus(
    val status: String? = null,
    val fingrid: FeedStatus? = null,
    val entsoe: FeedStatus? = null,
)

@Serializable
data class FeedStatus(
    /** Fingrid: ok, degraded, paused or off. ENTSO-E: ok, failing or not_configured. */
    val state: String? = null,
    val staleDatasets: Int? = null,
    val pausedUntil: String? = null,
    val lastSuccess: String? = null,
)

@Serializable
data class Prices(
    val dayAheadEurMwh: Double? = null,
    val dayAheadT: String? = null,
    /** FCR-N balancing energy down-regulation price (Fingrid 420). */
    val imbalance420: PriceValue? = null,
    /** FCR-N balancing energy up-regulation price (Fingrid 421). */
    val imbalance421: PriceValue? = null,
)

@Serializable
data class PriceValue(
    val eurMwh: Double? = null,
    val t: String? = null,
)

@Serializable
data class ProductionValue(
    val mw: Double? = null,
    val t: String? = null,
    val estimate: Boolean = false,
)

@Serializable
data class BorderValue(
    val link: String? = null,
    val mw: Double? = null,
    val t: String? = null,
    val exportCapMw: Double? = null,
    val importCapMw: Double? = null,
    val capT: String? = null,
)

/** The cache server's `/history` document: columnar series, `t` in epoch seconds of period starts. */
@Serializable
data class History(
    val from: String? = null,
    val to: String? = null,
    val resolution: String? = null,
    val series: Map<String, HistorySeries> = emptyMap(),
)

@Serializable
data class HistorySeries(
    val id: Int? = null,
    val key: String? = null,
    val unit: String? = null,
    val kind: String? = null,
    val t: List<Long> = emptyList(),
    val v: List<Double?> = emptyList(),
)

/** Chart ranges offered on the Transfers screen, as `/history` range values. */
enum class HistoryRange(val param: String, val hours: Long) {
    H6("6h", 6),
    H24("24h", 24),
    D7("7d", 168),
}

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}
