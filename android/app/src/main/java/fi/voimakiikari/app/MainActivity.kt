package fi.voimakiikari.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import fi.voimakiikari.app.ui.AppNavigation
import fi.voimakiikari.app.ui.SplashOverlay
import fi.voimakiikari.app.ui.theme.VoimakiikariTheme

class MainActivity : ComponentActivity() {

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        askNotificationsOnce()
        setContent {
            VoimakiikariTheme {
                SplashOverlay { AppNavigation() }
            }
        }
    }

    /** Alerts are on by default, so Android 13+ asks for the permission at first launch. */
    private fun askNotificationsOnce() {
        val alerts = (application as VoimakiikariApp).gridAlerts
        if (Build.VERSION.SDK_INT >= 33 && alerts.anyEnabled && !alerts.permissionAsked && !alerts.canNotify()) {
            alerts.permissionAsked = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
