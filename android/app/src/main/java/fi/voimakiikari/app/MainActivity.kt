package fi.voimakiikari.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fi.voimakiikari.app.ui.AppNavigation
import fi.voimakiikari.app.ui.theme.VoimakiikariTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoimakiikariTheme {
                AppNavigation()
            }
        }
    }
}
