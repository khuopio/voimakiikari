package fi.voimakiikari.app.ui.transfers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.voimakiikari.app.data.Cached
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.BorderState
import fi.voimakiikari.app.domain.ChartSeries
import fi.voimakiikari.app.domain.NetPosition
import fi.voimakiikari.app.domain.borderStates
import fi.voimakiikari.app.domain.chartSeries
import fi.voimakiikari.app.domain.netPosition
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.quietBorders
import fi.voimakiikari.app.ui.common.SnapshotPoller
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant

data class TransfersUiState(
    val now: Instant,
    /** Time of the newest real-time value in the snapshot. */
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val hasData: Boolean = false,
    val refreshing: Boolean = false,
    /** True when the last refresh failed; cached data, if any, is still shown. */
    val offline: Boolean = false,
    val borders: List<BorderState> = emptyList(),
    val quietCodes: Set<String> = emptySet(),
    val net: NetPosition? = null,
    val range: HistoryRange = HistoryRange.H24,
    val chart: List<ChartSeries> = emptyList(),
    val isolated: String? = null,
    /** Border outages in force now, by border code. */
    val borderOutages: Map<String, List<fi.voimakiikari.app.data.TransmissionOutage>> = emptyMap(),
    /** Border outages from `/outages`; null until loaded or from older servers. */
    val transmission: fi.voimakiikari.app.domain.TransmissionGroups? = null,
) {
    val activeBorders: List<BorderState> get() = borders.filter { it.border.code !in quietCodes }
    val quietBorders: List<BorderState> get() = borders.filter { it.border.code in quietCodes }
}

private data class Controls(
    val range: HistoryRange,
    val isolated: String?,
    val outages: fi.voimakiikari.app.data.OutageList?,
    val refreshing: Boolean,
    val offline: Boolean,
)

/**
 * Polls `/snapshot` every 60 seconds while the screen is visible (spec: "App refresh"), and
 * fetches history when the screen opens or the chart range changes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransfersViewModel(
    private val repository: PowerRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {

    private val range = MutableStateFlow(HistoryRange.H24)
    private val isolated = MutableStateFlow<String?>(null)
    private val poller = SnapshotPoller(repository, clock)

    /** The 24 h history is always loaded: it decides which borders are quiet. */
    private val history24h: Flow<Cached<History>?> = channelFlow {
        launch { repository.refreshBorderHistory(HistoryRange.H24) }
        repository.borderHistory(HistoryRange.H24).collect { send(it) }
    }

    private val chartHistory: Flow<Cached<History>?> = range.flatMapLatest { r ->
        channelFlow {
            if (r != HistoryRange.H24) launch { repository.refreshBorderHistory(r) }
            repository.borderHistory(r).collect { send(it) }
        }
    }

    /** `/outages` (shared with Production), refreshed every 5 minutes while shown. */
    private val outageList: Flow<Cached<fi.voimakiikari.app.data.OutageList>?> = channelFlow {
        launch {
            while (true) {
                repository.refreshOutages()
                kotlinx.coroutines.delay(5 * 60_000L)
            }
        }
        repository.outages.collect { send(it) }
    }

    private val controls: Flow<Controls> = combine(range, isolated, outageList, poller.refreshing, poller.offline) { r, i, o, busy, off ->
        Controls(r, i, o?.value, busy, off)
    }

    val uiState: StateFlow<TransfersUiState> = combine(
        repository.snapshot,
        poller.ticker,
        history24h,
        chartHistory,
        controls,
    ) { snapshot: Cached<Snapshot>?, now: Instant, h24: Cached<History>?, chart: Cached<History>?, c: Controls ->
        val states = borderStates(snapshot?.value, now)
        TransfersUiState(
            now = now,
            dataTime = parseInstant(snapshot?.value?.time),
            fetchedAt = snapshot?.fetchedAt,
            hasData = snapshot != null,
            refreshing = c.refreshing,
            offline = c.offline,
            borders = states,
            quietCodes = quietBorders(states, h24?.value),
            net = netPosition(states, snapshot?.value?.consumptionMw),
            range = c.range,
            chart = chartSeries(if (c.range == HistoryRange.H24) h24?.value else chart?.value),
            isolated = c.isolated,
            borderOutages = fi.voimakiikari.app.domain.borderOutages(snapshot?.value),
            transmission = c.outages?.transmission?.let { fi.voimakiikari.app.domain.groupTransmission(it, now) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransfersUiState(now = clock.instant()))

    fun selectRange(newRange: HistoryRange) {
        range.value = newRange
    }

    /** Tapping a legend entry shows that border alone; tapping it again shows all. */
    fun toggleIsolated(code: String) {
        isolated.update { if (it == code) null else code }
    }

    fun retry() {
        viewModelScope.launch {
            poller.refresh()
            repository.refreshBorderHistory(HistoryRange.H24)
            if (range.value != HistoryRange.H24) repository.refreshBorderHistory(range.value)
        }
    }

}
