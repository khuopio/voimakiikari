package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.Outage
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.data.TransmissionOutage
import java.time.Instant

/** Unplanned outages at least this big raise an alert (the server's OutageJson.ALERT_MW). Same rules as the web's lib/outages.ts. */
const val OUTAGE_ALERT_MW = 300.0

/** Wind and solar outages (icing, for one) alert in yellow: their output depends on the weather anyway. */
private val WEATHER_FUELS = setOf("wind", "solar")

enum class OutageLevel { RED, YELLOW }

/** Red for an unplanned outage, yellow for an unplanned wind or solar one; null when planned. */
fun Outage.level(): OutageLevel? = when {
    planned != false -> null
    fuel in WEATHER_FUELS -> OutageLevel.YELLOW
    else -> OutageLevel.RED
}

/** Unplanned outages in force now of at least [OUTAGE_ALERT_MW], red ones first, then by size. */
fun outageAlerts(snapshot: Snapshot?): List<Outage> =
    snapshot?.outages?.active.orEmpty()
        .filter { it.planned == false && (it.unavailableMw ?: 0.0) >= OUTAGE_ALERT_MW }
        .sortedWith(compareBy<Outage> { it.level() != OutageLevel.RED }.thenByDescending { it.unavailableMw ?: 0.0 })

/** The alert's colour: red if any alerting outage is red, else yellow. */
fun alertLevel(alerts: List<Outage>): OutageLevel? = when {
    alerts.isEmpty() -> null
    alerts.any { it.level() == OutageLevel.RED } -> OutageLevel.RED
    else -> OutageLevel.YELLOW
}

private val REACTOR_NAME = Regex("""(olkiluoto|loviisa|\b(?:ol|lo))[\s_-]*([123])\b""", RegexOption.IGNORE_CASE)

/** The reactor an outage is about, matched by unit name ("Olkiluoto 3", "OL3", "LOVIISA_2"). */
fun reactorOf(outage: Outage): Reactor? {
    val m = REACTOR_NAME.find(outage.unit ?: return null) ?: return null
    val prefix = if (m.groupValues[1].lowercase().startsWith("o")) "OL" else "LO"
    return REACTORS.firstOrNull { it.code == prefix + m.groupValues[2] }
}

/** The outage in force now for each reactor code, the biggest if there are several. */
fun reactorOutages(snapshot: Snapshot?): Map<String, Outage> {
    val out = mutableMapOf<String, Outage>()
    for (o in snapshot?.outages?.active.orEmpty()) {
        val code = reactorOf(o)?.code ?: continue
        val had = out[code]
        if (had == null || (o.unavailableMw ?: 0.0) > (had.unavailableMw ?: 0.0)) out[code] = o
    }
    return out
}

data class OutageGroups(val active: List<Outage>, val upcoming: List<Outage>)

/** Active outages biggest first, then the upcoming ones by start time; ended ones are dropped. */
fun groupOutages(list: List<Outage>, now: Instant): OutageGroups {
    val live = list.filter { o -> parseInstant(o.end)?.let { it > now } ?: true }
    val (active, upcoming) = live.partition { o -> parseInstant(o.start)?.let { it <= now } ?: true }
    return OutageGroups(
        active.sortedByDescending { it.unavailableMw ?: 0.0 },
        upcoming.sortedBy { parseInstant(it.start) ?: Instant.MAX },
    )
}

/** The display name: the unit, with its plant when that adds something. */
fun outageName(o: Outage): String {
    val unit = o.unit ?: "?"
    val plant = o.plant
    return if (plant != null && !unit.contains(plant, ignoreCase = true)) "$unit ($plant)" else unit
}

/** True when only part of the unit is out. */
fun Outage.isPartial(): Boolean {
    val out = unavailableMw ?: return false
    val installed = installedMw ?: return false
    return out < installed - 0.5
}

data class TransmissionGroups(val active: List<TransmissionOutage>, val upcoming: List<TransmissionOutage>)

/** Active border outages (server order), then upcoming ones by start; ended ones dropped. */
fun groupTransmission(list: List<TransmissionOutage>, now: Instant): TransmissionGroups {
    val live = list.filter { o -> parseInstant(o.end)?.let { it > now } ?: true }
    val (active, upcoming) = live.partition { o -> parseInstant(o.start)?.let { it <= now } ?: true }
    return TransmissionGroups(active, upcoming.sortedBy { parseInstant(it.start) ?: Instant.MAX })
}

/** Border outages in force now, by border code. */
fun borderOutages(snapshot: Snapshot?): Map<String, List<TransmissionOutage>> =
    snapshot?.outages?.transmission.orEmpty().filter { it.border != null }.groupBy { it.border!! }
