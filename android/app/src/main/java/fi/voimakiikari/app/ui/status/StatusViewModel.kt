package fi.voimakiikari.app.ui.status

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.ProductionSummary
import fi.voimakiikari.app.domain.STATUS_HISTORY_KEYS
import fi.voimakiikari.app.domain.StatusSummary
import fi.voimakiikari.app.domain.PRODUCTION_HISTORY_KEYS
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.domain.productionSummary
import fi.voimakiikari.app.domain.statusSummary
import fi.voimakiikari.app.ui.common.SnapshotPoller
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant

data class StatusUiState(
    val now: Instant,
    val hasData: Boolean = false,
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    val summary: StatusSummary? = null,
    val production: ProductionSummary? = null,
    val consumption6h: Points = Points.EMPTY,
    val production6h: Points = Points.EMPTY,
    /** Each production type for the last 6 hours, keyed by registry key. */
    val byType6h: Map<String, Points> = emptyMap(),
    /** Big unplanned production outages in force now. */
    val outageAlerts: List<fi.voimakiikari.app.data.Outage> = emptyList(),
)

/**
 * The Status screen: grid state, consumption, production and net import with their
 * 3-minute change, and a 6-hour chart. The 6 h history is refreshed every 3 minutes while
 * the screen is visible, so the changes stay current.
 */
class StatusViewModel(
    private val repository: PowerRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {

    private val poller = SnapshotPoller(repository, clock)

    private val history = channelFlow {
        launch {
            while (true) {
                repository.refreshHistory(STATUS_HISTORY_KEYS, HistoryRange.H6)
                delay(HISTORY_REFRESH_MILLIS)
            }
        }
        repository.history(STATUS_HISTORY_KEYS, HistoryRange.H6).collect { send(it) }
    }

    val uiState: StateFlow<StatusUiState> = combine(
        repository.snapshot,
        poller.ticker,
        history,
        poller.offline,
        poller.refreshing,
    ) { snapshot, now, h6, offline, refreshing ->
        val h = h6?.value
        StatusUiState(
            now = now,
            hasData = snapshot != null,
            dataTime = parseInstant(snapshot?.value?.time),
            fetchedAt = snapshot?.fetchedAt,
            offline = offline,
            refreshing = refreshing,
            summary = statusSummary(snapshot?.value, h, now),
            production = productionSummary(snapshot?.value, null, now),
            consumption6h = h.points("sys.consumption"),
            production6h = h.points("sys.production"),
            byType6h = PRODUCTION_HISTORY_KEYS.associateWith { h.points(it) },
            outageAlerts = fi.voimakiikari.app.domain.outageAlerts(snapshot?.value),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatusUiState(now = clock.instant()))

    fun retry() {
        viewModelScope.launch {
            poller.refresh()
            repository.refreshHistory(STATUS_HISTORY_KEYS, HistoryRange.H6)
        }
    }

    private companion object {
        const val HISTORY_REFRESH_MILLIS = 3 * 60_000L
    }
}
