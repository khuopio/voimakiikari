package fi.voimakiikari.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
private const val TABS_ROUTE = "tabs"

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val settings = (LocalContext.current.applicationContext as VoimakiikariApp).settings
    // Read once: changing the option takes effect the next time the app starts.
    val startPage = remember {
        Tab.entries.indexOfFirst { it.route == settings.startPage.value }.takeIf { it >= 0 } ?: Tab.Transfers.ordinal
    }
    // The tabs sit side by side in a pager, so a sideways swipe moves to the next or previous tab.
    // Charts keep their own sideways drag for the time marker.
    val pagerState = rememberPagerState(initialPage = startPage) { Tab.entries.size }
    val scope = rememberCoroutineScope()
    val backStack by navController.currentBackStackEntryAsState()
    val onTabs = backStack?.destination?.route != OPTIONS_ROUTE
    val repository = (LocalContext.current.applicationContext as VoimakiikariApp).repository
    val snapshot by repository.snapshot.collectAsStateWithLifecycle(initialValue = null)
    val maintenance by repository.maintenance.collectAsStateWithLifecycle()
    val notices = feedNotices(snapshot?.value?.serverStatus, maintenance)
    val navigateToTab: (Tab) -> Unit = { tab ->
        if (onTabs) {
            scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
        } else {
            // The pager is not laid out under Options, so jump there on its next layout.
            pagerState.requestScrollToPage(tab.ordinal)
            navController.popBackStack(TABS_ROUTE, inclusive = false)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = onTabs && pagerState.targetPage == tab.ordinal,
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
                    startDestination = TABS_ROUTE,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(TABS_ROUTE) {
                        HorizontalPager(
                            state = pagerState,
                            key = { Tab.entries[it].route },
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            when (Tab.entries[page]) {
                                Tab.Status -> StatusScreen(onOpenProduction = { navigateToTab(Tab.Production) })
                                Tab.Transfers -> TransfersScreen()
                                Tab.Production -> ProductionScreen()
                                Tab.Consumption -> ConsumptionScreen()
                                Tab.System -> SystemScreen()
                                Tab.Market -> PlaceholderScreen(Tab.Market.label)
                            }
                        }
                    }
                    composable(OPTIONS_ROUTE) { OptionsScreen(onBack = { navController.popBackStack() }) }
                }
            }
        }
    }
}
