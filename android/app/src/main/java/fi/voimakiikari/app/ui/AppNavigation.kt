package fi.voimakiikari.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.domain.feedNotices
import fi.voimakiikari.app.ui.common.FeedStatusNote
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import fi.voimakiikari.app.R
import fi.voimakiikari.app.ui.common.AppIcons
import fi.voimakiikari.app.ui.common.LocalOpenOptions
import fi.voimakiikari.app.ui.options.OptionsScreen
import androidx.compose.runtime.CompositionLocalProvider
import fi.voimakiikari.app.ui.common.PlaceholderScreen
import fi.voimakiikari.app.ui.consumption.ConsumptionScreen
import fi.voimakiikari.app.ui.production.ProductionScreen
import fi.voimakiikari.app.ui.system.SystemScreen
import fi.voimakiikari.app.ui.status.StatusScreen
import fi.voimakiikari.app.ui.transfers.TransfersScreen

/** The spec's five screens plus Consumption, in bottom-bar order. Transfers is the default tab. */
enum class Tab(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    Status("status", R.string.tab_status, AppIcons.Status),
    Transfers("transfers", R.string.tab_transfers, AppIcons.Transfers),
    Production("production", R.string.tab_production, AppIcons.Production),
    Consumption("consumption", R.string.tab_consumption, AppIcons.Consumption),
    System("system", R.string.tab_system, AppIcons.System),
    Market("market", R.string.tab_market, AppIcons.Market),
}

private const val OPTIONS_ROUTE = "options"

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val settings = (LocalContext.current.applicationContext as VoimakiikariApp).settings
    // Read once: changing the option takes effect the next time the app starts.
    val startRoute = remember { Tab.entries.firstOrNull { it.route == settings.startPage.value }?.route ?: Tab.Transfers.route }
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination
    val repository = (LocalContext.current.applicationContext as VoimakiikariApp).repository
    val snapshot by repository.snapshot.collectAsStateWithLifecycle(initialValue = null)
    val maintenance by repository.maintenance.collectAsStateWithLifecycle()
    val notices = feedNotices(snapshot?.value?.serverStatus, maintenance)
    val navigateToTab: (Tab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = current?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = { navigateToTab(tab) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = {
                            // One line always: long labels such as "Järjestelmä" shrink instead of wrapping.
                            BasicText(
                                stringResource(tab.label),
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp),
                                style = LocalTextStyle.current.copy(color = LocalContentColor.current),
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            CompositionLocalProvider(LocalOpenOptions provides { navController.navigate(OPTIONS_ROUTE) { launchSingleTop = true } }) {
                FeedStatusNote(notices)
                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(Tab.Status.route) { StatusScreen(onOpenProduction = { navigateToTab(Tab.Production) }) }
                    composable(Tab.Transfers.route) { TransfersScreen() }
                    composable(Tab.Production.route) { ProductionScreen() }
                    composable(Tab.Consumption.route) { ConsumptionScreen() }
                    composable(Tab.System.route) { SystemScreen() }
                    composable(Tab.Market.route) { PlaceholderScreen(Tab.Market.label) }
                    composable(OPTIONS_ROUTE) { OptionsScreen(onBack = { navController.popBackStack() }) }
                }
            }
        }
    }
}
