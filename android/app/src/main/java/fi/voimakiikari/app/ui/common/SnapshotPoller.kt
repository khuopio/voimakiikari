package fi.voimakiikari.app.ui.common

import fi.voimakiikari.app.data.Cached
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.time.Instant

/**
 * Refreshes `/snapshot` every 60 seconds for as long as [ticker] is collected, which a
 * ViewModel does only while its screen is visible (spec: "App refresh").
 */
class SnapshotPoller(
    private val repository: PowerRepository,
    private val clock: Clock = Clock.systemUTC(),
    private val intervalMillis: Long = 60_000L,
) {
    private val _refreshing = MutableStateFlow(false)
    private val _offline = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** True when the last refresh failed; the cached snapshot is still shown. */
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    /** The current time, emitted before and after each refresh. */
    val ticker: Flow<Instant> = flow {
        while (true) {
            emit(clock.instant())
            refresh()
            emit(clock.instant())
            delay(intervalMillis)
        }
    }

    suspend fun refresh() {
        _refreshing.value = true
        _offline.value = repository.refreshSnapshot().isFailure
        _refreshing.value = false
    }
}

/**
 * Cached history for [keys] over [range], refreshed now and every [periodMillis] for as long
 * as the flow is collected.
 */
fun PowerRepository.liveHistory(
    keys: List<String>,
    range: HistoryRange,
    periodMillis: Long = 3 * 60_000L,
): Flow<Cached<History>?> =
    channelFlow {
        launch {
            while (true) {
                refreshHistory(keys, range)
                delay(periodMillis)
            }
        }
        history(keys, range).collect { send(it) }
    }
