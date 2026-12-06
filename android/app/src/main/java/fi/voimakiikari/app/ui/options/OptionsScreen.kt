package fi.voimakiikari.app.ui.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import fi.voimakiikari.app.ui.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.voimakiikari.app.R
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.ui.common.AppIcons
import fi.voimakiikari.app.ui.common.SourceFooter

/** Options (Asetukset): layout and alerts. Opened from the gear on each screen. */
@Composable
fun OptionsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val settings = (LocalContext.current.applicationContext as VoimakiikariApp).settings
    val compact by settings.compactLayout.collectAsStateWithLifecycle()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, contentDescription = stringResource(R.string.back)) }
            Text(stringResource(R.string.options_title), style = MaterialTheme.typography.headlineSmall)
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.options_layout), style = MaterialTheme.typography.titleMedium)
                OptionSwitch(
                    label = stringResource(R.string.option_compact),
                    description = stringResource(R.string.option_compact_description),
                    checked = compact,
                    onChange = settings::setCompactLayout,
                )
            }
        }
        StartPageCard(settings)
        AlertsCard()
        SourceFooter()
    }
}

@Composable
fun OptionSwitch(label: String, checked: Boolean, description: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StartPageCard(settings: fi.voimakiikari.app.AppSettings) {
    val start by settings.startPage.collectAsStateWithLifecycle()
    val selected = start ?: Tab.Transfers.route
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup()) {
            Text(stringResource(R.string.option_start_page), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.option_start_page_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (tab in Tab.entries) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = tab.route == selected,
                            onClick = { settings.setStartPage(tab.route) },
                            role = Role.RadioButton,
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = tab.route == selected, onClick = null)
                    Text(stringResource(tab.label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
