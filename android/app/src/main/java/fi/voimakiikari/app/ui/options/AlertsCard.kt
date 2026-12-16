package fi.voimakiikari.app.ui.options

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.voimakiikari.app.R
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.ui.common.TitleWithTip

/** On/off switches for the phone notifications, and a hint when Android blocks them. */
@Composable
fun AlertsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val alerts = (context.applicationContext as VoimakiikariApp).gridAlerts
    val gridOn by alerts.gridEnabled.collectAsStateWithLifecycle()
    val frequencyOn by alerts.frequencyEnabled.collectAsStateWithLifecycle()
    val inertiaOn by alerts.inertiaEnabled.collectAsStateWithLifecycle()
    var canNotify by remember { mutableStateOf(alerts.canNotify()) }
    LifecycleResumeEffect(Unit) {
        canNotify = alerts.canNotify()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canNotify = granted
    }
    fun askIfNeeded() {
        if (!alerts.canNotify() && Build.VERSION.SDK_INT >= 33) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            TitleWithTip(
                stringResource(R.string.alerts_title),
                stringResource(R.string.tip_alerts),
                MaterialTheme.typography.titleMedium,
            )
            OptionSwitch(stringResource(R.string.alert_grid_switch), gridOn) { on ->
                alerts.setGridEnabled(on)
                if (on) askIfNeeded()
            }
            OptionSwitch(stringResource(R.string.alert_frequency_switch), frequencyOn) { on ->
                alerts.setFrequencyEnabled(on)
                if (on) askIfNeeded()
            }
            OptionSwitch(stringResource(R.string.alert_inertia_switch), inertiaOn) { on ->
                alerts.setInertiaEnabled(on)
                if (on) askIfNeeded()
            }
            if ((gridOn || frequencyOn || inertiaOn) && !canNotify) {
                Text(
                    stringResource(R.string.alerts_blocked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }) { Text(stringResource(R.string.alerts_open_settings)) }
            }
        }
    }
}
