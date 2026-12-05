package fi.voimakiikari.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import fi.voimakiikari.app.R
import fi.voimakiikari.app.ui.common.AppIcons
import fi.voimakiikari.app.ui.common.PlaceholderScreen
import fi.voimakiikari.app.ui.transfers.TransfersScreen

/** The five screens from the spec, in bottom-bar order. Transfers is the default tab. */
enum class Tab(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    Status("status", R.string.tab_status, AppIcons.Status),
    Transfers("transfers", R.string.tab_transfers, AppIcons.Transfers),
    Production("production", R.string.tab_production, AppIcons.Production),
    System("system", R.string.tab_system, AppIcons.System),
    Market("market", R.string.tab_market, AppIcons.Market),
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = current?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Tab.Transfers.route,
            modifier = Modifier.padding(padding),
        ) {
            composable(Tab.Transfers.route) { TransfersScreen() }
            for (tab in Tab.entries) {
                if (tab == Tab.Transfers) continue
                composable(tab.route) { PlaceholderScreen(tab.label) }
            }
        }
    }
}
