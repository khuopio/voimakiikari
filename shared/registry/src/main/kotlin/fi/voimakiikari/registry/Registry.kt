package fi.voimakiikari.registry

/**
 * The static Fingrid dataset registry shared by the cache server and the apps.
 *
 * Source of truth: claude/voimakiikari-spec.md, sections "Dataset registry" and
 * "Registry verification". IDs were checked against data.fingrid.fi on 5 December 2026.
 * This module has no dependencies so that the Android app can include it as is.
 */

enum class Category { BORDER_FLOW, BORDER_CAPACITY, PRODUCTION, SYSTEM, FORECAST, MARKET, WEATHER }

/**
 * Measured values go to the sample table. Forecast-like values (forecasts and
 * capacities published ahead of time) go to the forecast table, where a newer
 * fetch replaces the value for the same period.
 */
enum class Kind { MEASURED, FORECAST }

/** Polling tier from the spec's "Polling and caching" table. */
enum class Tier(val intervalMinutes: Int) {
    T1(3),
    T2(6),
    T3(15),
    T4(60),
}

data class Dataset(
    val id: Int,
    /** Stable key used in API responses, for example `flow.SE1` or `prod.wind`. */
    val key: String,
    val unit: String,
    /** Period of one published value, in minutes. */
    val periodMin: Int,
    val category: Category,
    val tier: Tier,
    val kind: Kind = Kind.MEASURED,
)

enum class LinkType(val json: String) { AC("AC"), DC("DC"), NONE("none") }

data class Border(
    val code: String,
    val nameFi: String,
    val nameEn: String,
    val linkType: LinkType,
    val flowDatasetId: Int,
    /** Multiplier that turns the published value into positive = export from Finland. */
    val sign: Int,
    /** Fingrid's intraday capacities: what is still free for intraday trade, not the link's size. */
    val exportCapId: Int?,
    val importCapId: Int?,
    val color: String,
    /**
     * The most the link can carry for the market, in MW, the same in both directions. Fingrid's
     * maximum NTC: Fenno-Skan 1+2 1,200 MW and Estlink 1+2 1,016 MW; FI-SE1 2,000 MW each way
     * since the Aurora Line (November 2025). Null where Fingrid gives no figure.
     */
    val linkMw: Int? = null,
)

data class ProductionType(
    val key: String,
    val nameFi: String,
    val nameEn: String,
    val datasetId: Int,
    val color: String,
    val isForecast: Boolean,
    val isFossilFree: Boolean,
)

object Registry {

    val datasets: List<Dataset> = listOf(
        // Tier 1, every 3 minutes: six border flows, total production, consumption, net import.
        Dataset(87, "flow.SE1", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(89, "flow.SE3", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(180, "flow.EE", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(187, "flow.NO", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(90, "flow.AX_SE", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(195, "flow.RU", "MW", 3, Category.BORDER_FLOW, Tier.T1),
        Dataset(192, "sys.production", "MW", 3, Category.SYSTEM, Tier.T1),
        Dataset(193, "sys.consumption", "MW", 3, Category.SYSTEM, Tier.T1),
        Dataset(194, "sys.netImport", "MW", 3, Category.SYSTEM, Tier.T1),

        // Tier 2, every 6 minutes: other real-time series.
        Dataset(188, "prod.nuclear", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(181, "prod.wind", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(191, "prod.hydro", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(201, "prod.districtHeating", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(202, "prod.industrial", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(205, "prod.reserveAndSmall", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(183, "prod.peakLoad", "MW", 3, Category.PRODUCTION, Tier.T2),
        Dataset(209, "sys.gridState", "state", 3, Category.SYSTEM, Tier.T2),
        Dataset(177, "sys.frequency", "Hz", 3, Category.SYSTEM, Tier.T2),
        Dataset(265, "sys.co2Consumed", "gCO2/kWh", 3, Category.SYSTEM, Tier.T2),
        Dataset(266, "sys.co2Produced", "gCO2/kWh", 3, Category.SYSTEM, Tier.T2),
        Dataset(371, "sys.boilers", "MW", 1, Category.SYSTEM, Tier.T2),
        // Battery storage: 399 is charging power, 398 discharging power; both always positive.
        Dataset(399, "sys.battery", "MW", 3, Category.SYSTEM, Tier.T2),
        Dataset(398, "sys.batteryDischarge", "MW", 3, Category.SYSTEM, Tier.T2),
        Dataset(198, "sys.surplus", "MW", 3, Category.SYSTEM, Tier.T2),

        // Tier 3, every 15 minutes: 15-minute series.
        Dataset(245, "fc.wind", "MW", 15, Category.FORECAST, Tier.T3, Kind.FORECAST),
        // 248 replaces 247 for solar: same forecast, updated every 15 minutes instead of daily.
        Dataset(248, "fc.solar", "MW", 15, Category.FORECAST, Tier.T3, Kind.FORECAST),
        Dataset(241, "fc.production", "MW", 15, Category.FORECAST, Tier.T3, Kind.FORECAST),
        Dataset(420, "price.imbalance420", "EUR/MWh", 15, Category.MARKET, Tier.T3),
        Dataset(421, "price.imbalance421", "EUR/MWh", 15, Category.MARKET, Tier.T3),
        Dataset(260, "sys.kineticEnergy", "GWs", 15, Category.SYSTEM, Tier.T3),
        // Activated mFRR balancing regulation (säätösähkö), maximum power of each quarter hour.
        // Scheduled activation (SA) carries almost all of it; down values are negative.
        Dataset(385, "reg.upSA", "MW", 15, Category.SYSTEM, Tier.T3),
        Dataset(386, "reg.downSA", "MW", 15, Category.SYSTEM, Tier.T3),

        // Tier 4, hourly: intraday capacities and the daily consumption forecast.
        Dataset(44, "cap.SE1.export", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(38, "cap.SE1.import", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(45, "cap.SE3.export", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(39, "cap.SE3.import", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(114, "cap.EE.export", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(111, "cap.EE.import", "MW", 15, Category.BORDER_CAPACITY, Tier.T4, Kind.FORECAST),
        Dataset(165, "fc.consumption", "MW", 15, Category.FORECAST, Tier.T4, Kind.FORECAST),
        // Direct activation (DA) of mFRR balancing regulation is rare, so hourly is enough.
        Dataset(390, "reg.upDA", "MW", 15, Category.SYSTEM, Tier.T4),
        Dataset(389, "reg.downDA", "MW", 15, Category.SYSTEM, Tier.T4),
        // Temperatures change slowly; hourly polling leaves budget for the regulation series.
        Dataset(196, "temp.oulu", "°C", 3, Category.WEATHER, Tier.T4),
        Dataset(185, "temp.rovaniemi", "°C", 3, Category.WEATHER, Tier.T4),
        // Installed capacities, for "share of capacity" figures in the app.
        Dataset(424, "cap.battery", "MW", 60, Category.SYSTEM, Tier.T4),
        Dataset(268, "cap.wind", "MW", 60, Category.SYSTEM, Tier.T4),
    )

    val borders: List<Border> = listOf(
        Border("SE1", "Pohjois-Ruotsi", "Northern Sweden", LinkType.AC, 87, +1, 44, 38, "#2E7D32", linkMw = 2000),
        Border("SE3", "Keski-Ruotsi", "Central Sweden", LinkType.DC, 89, +1, 45, 39, "#1565C0", linkMw = 1200),
        Border("EE", "Viro", "Estonia", LinkType.DC, 180, +1, 114, 111, "#6A1B9A", linkMw = 1016),
        Border("NO", "Norja", "Norway", LinkType.AC, 187, +1, null, null, "#C62828"),
        // Open question in the spec: whether the Åland cable is AC or DC.
        Border("AX_SE", "Ahvenanmaa–Ruotsi", "Åland–Sweden", LinkType.AC, 90, +1, null, null, "#00838F"),
        Border("RU", "Venäjä", "Russia", LinkType.NONE, 195, +1, null, null, "#757575"),
    )

    val productionTypes: List<ProductionType> = listOf(
        ProductionType("nuclear", "Ydinvoima", "Nuclear", 188, "#F9A825", isForecast = false, isFossilFree = true),
        ProductionType("wind", "Tuulivoima", "Wind", 181, "#4FC3F7", isForecast = false, isFossilFree = true),
        ProductionType("hydro", "Vesivoima", "Hydro", 191, "#1E88E5", isForecast = false, isFossilFree = true),
        ProductionType("districtHeating", "Kaukolämmön yhteistuotanto", "District heating CHP", 201, "#8D6E63", isForecast = false, isFossilFree = false),
        ProductionType("industrial", "Teollisuuden yhteistuotanto", "Industrial CHP", 202, "#6D4C41", isForecast = false, isFossilFree = false),
        ProductionType("reserveAndSmall", "Varavoima ja pientuotanto", "Reserve plants and small-scale", 205, "#9E9E9E", isForecast = false, isFossilFree = false),
        ProductionType("peakLoad", "Huipputehoreservi", "Peak load power", 183, "#E53935", isForecast = false, isFossilFree = false),
        ProductionType("solar", "Aurinkovoima (arvio)", "Solar (estimate)", 248, "#FFD54F", isForecast = true, isFossilFree = true),
    )

    private val byId: Map<Int, Dataset> = datasets.associateBy { it.id }
    private val byKey: Map<String, Dataset> = datasets.associateBy { it.key }

    fun dataset(id: Int): Dataset? = byId[id]
    fun dataset(key: String): Dataset? = byKey[key]

    /** Fingrid calls per day if every dataset is polled once per tier interval. */
    fun callsPerDay(): Int = datasets.sumOf { 24 * 60 / it.tier.intervalMinutes }

    /** Fingrid power system state codes (dataset 209). */
    fun gridState(code: Int?): String? = when (code) {
        1 -> "normal"
        2 -> "endangered"
        3 -> "disturbance"
        4 -> "blackout"
        5 -> "restoring"
        else -> null
    }
}
