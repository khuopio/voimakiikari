package fi.voimakiikari.app.ui.production

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.voimakiikari.app.data.Cached
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.Outage
import fi.voimakiikari.app.data.OutageList
import fi.voimakiikari.app.domain.OutageGroups
import fi.voimakiikari.app.domain.groupOutages
import fi.voimakiikari.app.domain.reactorOutages
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.domain.PRODUCTION_HISTORY_KEYS
import fi.voimakiikari.app.domain.ProductionSummary
import fi.voimakiikari.app.domain.REACTORS
import fi.voimakiikari.app.domain.ReactorRow
import fi.voimakiikari.app.domain.reactorRows
import fi.voimakiikari.app.domain.Stacked
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.domain.productionSummary
import fi.voimakiikari.app.domain.ForecastRange
import fi.voimakiikari.app.domain.WIND_FORECAST_KEY
import fi.voimakiikari.app.domain.forecastRange
import fi.voimakiikari.app.domain.stack
import fi.voimakiikari.app.ui.common.SnapshotPoller
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant

data class ProductionUiState(
    val now: Instant,
    val hasData: Boolean = false,
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    val summary: ProductionSummary = ProductionSummary(emptyList(), null, null),
    val range: HistoryRange = HistoryRange.H24,
    val stacked: Stacked = Stacked(LongArray(0), emptyList(), emptyList()),
    /** Each type's own series over [range], by series key, for the enlarged graph; also the wind forecast, into the future. */
    val series: Map<String, Points> = emptyMap(),
    /** Fingrid's wind forecast over the next [FORECAST_HOURS] hours. */
    val windForecast: ForecastRange? = null,
    /** Individual reactors; empty when the server sends none. */
    val reactors: List<ReactorRow> = emptyList(),
    /** The reactor chart's own range and each reactor's series over it, by reactor code. */
    val reactorRange: HistoryRange = HistoryRange.H24,
    val reactorSeries: Map<String, Points> = emptyMap(),
    /** Outages from `/outages`; null until the first answer (or when the server has none). */
    val outages: OutageGroups? = null,
    /** The outage list could not be loaded and nothing is cached. */
    val outagesFailed: Boolean = false,
    val outageSummary: fi.voimakiikari.app.data.OutageSummary? = null,
    /** The outage in force now per reactor code. */
    val reactorOutages: Map<String, Outage> = emptyMap(),
) {
    val chartFrom: Instant get() = now.minus(Duration.ofHours(range.hours))
    val reactorFrom: Instant get() = now.minus(Duration.ofHours(reactorRange.hours))

    companion object {
        /** How far ahead the wind forecast is shown. */
        const val FORECAST_HOURS = 24L
    }
}

/**
 * The Production screen. The 24 h history of every type is refreshed every 3 minutes while the
 * screen is visible: it gives the 3-minute change, the sparklines and today's minimum and maximum.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProductionViewModel(
    private val repository: PowerRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {

    private val keys = PRODUCTION_HISTORY_KEYS + WIND_FORECAST_KEY
    private val reactorKeys = REACTORS.map { it.seriesKey }
    private val reactorRange = MutableStateFlow(HistoryRange.H24)
    private val poller = SnapshotPoller(repository, clock)
    private val range = MutableStateFlow(HistoryRange.H24)

    private val history24h: Flow<Cached<History>?> = channelFlow {
        launch {
            while (true) {
                repository.refreshHistory(keys, HistoryRange.H24)
                delay(HISTORY_REFRESH_MILLIS)
            }
        }
        repository.history(keys, HistoryRange.H24).collect { send(it) }
    }

    private val chartHistory: Flow<Cached<History>?> = range.flatMapLatest { r ->
        channelFlow {
            if (r != HistoryRange.H24) launch { repository.refreshHistory(keys, r) }
            repository.history(keys, r).collect { send(it) }
        }
    }

    /** The reactor chart's history for its own range, refreshed every 3 minutes while shown. */
    private val reactorHistory: Flow<Pair<HistoryRange, Cached<History>?>> = reactorRange.flatMapLatest { r ->
        channelFlow {
            launch {
                while (true) {
                    repository.refreshHistory(reactorKeys, r)
                    delay(HISTORY_REFRESH_MILLIS)
                }
            }
            repository.history(reactorKeys, r).collect { send(r to it) }
        }
    }

    private val outagesFailed = MutableStateFlow(false)

    /** `/outages`, refreshed every 5 minutes while shown. */
    private val outageList: Flow<Cached<OutageList>?> = channelFlow {
        launch {
            while (true) {
                outagesFailed.value = repository.refreshOutages().isFailure
                delay(OUTAGE_REFRESH_MILLIS)
            }
        }
        repository.outages.collect { send(it) }
    }

    private val status = combine(poller.offline, poller.refreshing, range, reactorHistory, combine(outageList, outagesFailed) { a, b -> a to b }) { off, busy, r, reactors, outages ->
        Status(off, busy, r, reactors.first, reactors.second?.value, outages.first?.value, outages.second && outages.first == null)
    }

    private data class Status(
        val offline: Boolean,
        val refreshing: Boolean,
        val range: HistoryRange,
        val reactorRange: HistoryRange,
        val reactorHistory: History?,
        val outages: OutageList?,
        val outagesFailed: Boolean,
    )

    val uiState: StateFlow<ProductionUiState> = combine(
        repository.snapshot,
        poller.ticker,
        history24h,
        chartHistory,
        status,
    ) { snapshot, now, h24, chart, st ->
        val (offline, refreshing, r, rr, reactorHistory) = st
        val chartData = if (r == HistoryRange.H24) h24?.value else chart?.value
        ProductionUiState(
            now = now,
            hasData = snapshot != null,
            dataTime = parseInstant(snapshot?.value?.time),
            fetchedAt = snapshot?.fetchedAt,
            offline = offline,
            refreshing = refreshing,
            summary = productionSummary(snapshot?.value, h24?.value, now),
            range = r,
            // Largest steady sources at the bottom, in registry order.
            stacked = stack(chartData, PRODUCTION_HISTORY_KEYS, now.epochSecond - r.hours * 3600),
            series = keys.associateWith { chartData.points(it).since(now.epochSecond - r.hours * 3600) },
            windForecast = forecastRange(h24?.value, WIND_FORECAST_KEY, now, ProductionUiState.FORECAST_HOURS),
            reactors = reactorRows(snapshot?.value, reactorHistory, now),
            reactorRange = rr,
            reactorSeries = REACTORS.associate { it.code to reactorHistory.points(it.seriesKey).since(now.epochSecond - rr.hours * 3600) },
            outages = st.outages?.let { groupOutages(it.outages, now) },
            outagesFailed = st.outagesFailed,
            outageSummary = snapshot?.value?.outages,
            reactorOutages = reactorOutages(snapshot?.value),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductionUiState(now = clock.instant()))

    fun selectRange(newRange: HistoryRange) {
        range.value = newRange
    }

    fun selectReactorRange(newRange: HistoryRange) {
        reactorRange.value = newRange
    }

    fun retry() {
        viewModelScope.launch {
            poller.refresh()
            repository.refreshHistory(keys, HistoryRange.H24)
        }
    }

    private companion object {
        const val HISTORY_REFRESH_MILLIS = 3 * 60_000L
        const val OUTAGE_REFRESH_MILLIS = 5 * 60_000L
    }
}
