package fi.voimakiikari.app.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.voimakiikari.app.data.Cached
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.data.Snapshot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant

/** What every live screen gets: the snapshot, one history request and the poll state. */
data class LiveData(
    val now: Instant,
    val snapshot: Cached<Snapshot>?,
    val history: History?,
    val offline: Boolean,
    val refreshing: Boolean,
)

/**
 * Base for screens that show the snapshot plus one history request: polls `/snapshot`
 * every 60 s and the history every 3 min while the screen is visible.
 */
abstract class LiveViewModel<S>(
    private val repository: PowerRepository,
    private val historyKeys: List<String>,
    private val historyRange: HistoryRange,
    initial: S,
    clock: Clock = Clock.systemUTC(),
) : ViewModel() {

    private val poller = SnapshotPoller(repository, clock)

    protected abstract fun build(data: LiveData): S

    val uiState: StateFlow<S> = combine(
        repository.snapshot,
        poller.ticker,
        repository.liveHistory(historyKeys, historyRange),
        poller.offline,
        poller.refreshing,
    ) { snapshot, now, history, offline, refreshing ->
        build(LiveData(now, snapshot, history?.value, offline, refreshing))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    fun retry() {
        viewModelScope.launch {
            poller.refresh()
            repository.refreshHistory(historyKeys, historyRange)
        }
    }
}
