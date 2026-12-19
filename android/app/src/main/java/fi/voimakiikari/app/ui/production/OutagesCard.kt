package fi.voimakiikari.app.ui.production

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.voimakiikari.app.R
import fi.voimakiikari.app.data.Outage
import fi.voimakiikari.app.domain.isPartial
import fi.voimakiikari.app.domain.outageName
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.ui.common.HelsinkiZone
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.app.ui.common.helsinkiDateClock
import java.time.Instant

/** Red for unplanned outages, as on the web. */
val OutageRed = Color(0xFFC62828)

/** Clock time in Finnish time, with the date when it is not today. */
fun outageTime(text: String?, now: Instant): String {
    val t = parseInstant(text) ?: return "?"
    return if (t.atZone(HelsinkiZone).toLocalDate() == now.atZone(HelsinkiZone).toLocalDate()) t.helsinkiClock() else t.helsinkiDateClock()
}

@Composable
private fun fuelName(fuel: String?): String = stringResource(
    when (fuel) {
        "nuclear" -> R.string.fuel_nuclear
        "hydro" -> R.string.fuel_hydro
        "wind" -> R.string.fuel_wind
        "solar" -> R.string.fuel_solar
        "biomass" -> R.string.fuel_biomass
        "coal" -> R.string.fuel_coal
        "gas" -> R.string.fuel_gas
        "oil" -> R.string.fuel_oil
        "peat" -> R.string.fuel_peat
        "storage" -> R.string.fuel_storage
        else -> R.string.fuel_other
    },
)

/** The reactor row's note: "Outage until 21.12. 15:00", or how many MW are out when only part is. */
@Composable
fun reactorOutageText(o: Outage, now: Instant): String {
    val until = outageTime(o.end, now)
    return if (o.isPartial()) stringResource(R.string.reactor_outage_partial, formatMw(o.unavailableMw ?: 0.0), until)
    else stringResource(R.string.reactor_outage, until)
}

/** Current outages biggest first, then those starting in the next 7 days; from `/outages`. */
@Composable
internal fun OutagesCard(state: ProductionUiState) {
    val groups = state.outages
    if (groups == null && !state.outagesFailed) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.outages_title), style = MaterialTheme.typography.titleMedium)
            if (groups == null) {
                Text(stringResource(R.string.outages_unavailable), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val summary = state.outageSummary
            if (summary != null && (summary.count ?: 0) > 0) {
                Text(
                    stringResource(R.string.outages_total, formatMw(summary.unavailableMw ?: 0.0), formatMw(summary.unplannedMw ?: 0.0)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(stringResource(R.string.outages_now), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            if (groups.active.isEmpty()) Muted(stringResource(R.string.outages_none))
            groups.active.forEach { OutageRow(it, state.now) }
            Text(stringResource(R.string.outages_upcoming), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            if (groups.upcoming.isEmpty()) Muted(stringResource(R.string.outages_none_upcoming))
            groups.upcoming.forEach { OutageRow(it, state.now) }
            Muted(stringResource(R.string.outages_note), Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun OutageRow(o: Outage, now: Instant) {
    HorizontalDivider()
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val unplanned = o.planned == false
            Text(
                stringResource(if (unplanned) R.string.outage_unplanned else R.string.outage_planned),
                style = MaterialTheme.typography.labelSmall,
                color = if (unplanned) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (unplanned) OutageRed else MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
            Text(outageName(o), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val size = when {
                o.isPartial() -> stringResource(R.string.outage_out_of, formatMw(o.unavailableMw ?: 0.0), formatMw(o.installedMw ?: 0.0))
                o.unavailableMw != null -> stringResource(R.string.mw_value, formatMw(o.unavailableMw))
                o.maxUnavailableMw != null -> stringResource(R.string.outage_up_to, formatMw(o.maxUnavailableMw))
                else -> ""
            }
            Text(size, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
        val reason = o.reason?.let { " · $it" } ?: ""
        Muted(fuelName(o.fuel) + " · " + stringResource(R.string.outage_from_to, outageTime(o.start, now), outageTime(o.end, now)) + reason)
    }
}

/** The Status screen's red note for big unplanned outages; opens Production. */
@Composable
fun OutageAlertCard(alerts: List<Outage>, now: Instant, onOpen: () -> Unit) {
    if (alerts.isEmpty()) return
    val text = if (alerts.size == 1) {
        val o = alerts.first()
        stringResource(R.string.outage_alert, outageName(o), formatMw(o.unavailableMw ?: 0.0), outageTime(o.start, now))
    } else {
        stringResource(R.string.outage_alerts, formatMw(alerts.sumOf { it.unavailableMw ?: 0.0 }))
    }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = OutageRed, contentColor = Color.White),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.outage_alert_more) + " →", style = MaterialTheme.typography.bodySmall)
        }
    }
}
