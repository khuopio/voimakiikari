package fi.voimakiikari.app.ui.transfers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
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
import fi.voimakiikari.app.data.TransmissionOutage
import fi.voimakiikari.app.domain.TransmissionGroups
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.localName
import fi.voimakiikari.app.ui.production.OutageRed
import fi.voimakiikari.app.ui.production.outageTime
import fi.voimakiikari.registry.Registry
import java.time.Instant

@Composable
private fun borderLabel(code: String?): String =
    Registry.borders.firstOrNull { it.code == code }?.localName() ?: (code ?: "?")

/** The border card's note for an outage in force: "Export limited to 1 100 MW until 19:00". */
@Composable
fun borderOutageText(o: TransmissionOutage, now: Instant): String? {
    val mw = o.availableMw ?: return null
    if (o.end == null) return null
    return stringResource(
        if (o.direction == "export") R.string.border_outage_export else R.string.border_outage_import,
        formatMw(mw),
        outageTime(o.end, now),
    )
}

/** Border outages in force now and starting in the next 7 days, from `/outages`. */
@Composable
fun TransmissionCard(groups: TransmissionGroups, now: Instant) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.transmission_title), style = MaterialTheme.typography.titleMedium)
            if (groups.active.isEmpty() && groups.upcoming.isEmpty()) Muted(stringResource(R.string.transmission_none))
            for ((title, items) in listOf(R.string.outages_now to groups.active, R.string.outages_upcoming to groups.upcoming)) {
                if (items.isEmpty()) continue
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                items.forEach { OutageItem(it, now) }
            }
            Muted(stringResource(R.string.transmission_note), Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun OutageItem(o: TransmissionOutage, now: Instant) {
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
            val name = borderLabel(o.border)
            Text(
                stringResource(if (o.direction == "export") R.string.transmission_export else R.string.transmission_import, name),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }
        val size = when {
            o.availableMw != null -> stringResource(R.string.transmission_available, formatMw(o.availableMw))
            o.minAvailableMw != null -> stringResource(R.string.transmission_available_up_to, formatMw(o.minAvailableMw))
            else -> null
        }
        size?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold) }
        val assets = o.assets.joinToString(", ").let { if (it.isEmpty()) "" else "$it · " }
        val reason = o.reason?.let { " · $it" } ?: ""
        Muted(assets + stringResource(R.string.outage_from_to, outageTime(o.start, now), outageTime(o.end, now)) + reason)
    }
}
