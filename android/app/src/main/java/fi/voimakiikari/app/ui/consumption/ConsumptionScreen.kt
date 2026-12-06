package fi.voimakiikari.app.ui.consumption

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fi.voimakiikari.app.R
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.isStale
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.TitleWithTip
import fi.voimakiikari.app.ui.common.DataHeader
import fi.voimakiikari.app.ui.common.LiveData
import fi.voimakiikari.app.ui.common.LiveViewModel
import fi.voimakiikari.app.ui.common.LoadingOrError
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.changeText
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.staleAware
import fi.voimakiikari.registry.Registry
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant

/** A value from the snapshot with its age and its change over the last period. */
data class Reading(val mw: Double?, val time: Instant?, val stale: Boolean, val changeMw: Double?)

data class ConsumptionUiState(
    val now: Instant,
    val hasData: Boolean = false,
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    val consumption: Reading? = null,
    val boilers: Reading? = null,
    val charging: Reading? = null,
    val discharging: Reading? = null,
    val batteryCapacityMw: Double? = null,
    val consumption24h: Points = Points.EMPTY,
    val forecast: Points = Points.EMPTY,
    val boilers24h: Points = Points.EMPTY,
    val charging24h: Points = Points.EMPTY,
    val discharging24h: Points = Points.EMPTY,
)

private val KEYS = listOf("sys.consumption", "fc.consumption", "sys.boilers", "sys.battery", "sys.batteryDischarge")

class ConsumptionViewModel(repository: PowerRepository) : LiveViewModel<ConsumptionUiState>(
    repository,
    historyKeys = KEYS,
    historyRange = HistoryRange.H24,
    initial = ConsumptionUiState(now = Instant.now()),
) {
    override fun build(data: LiveData): ConsumptionUiState {
        val s = data.snapshot?.value
        val h = data.history
        fun reading(key: String, field: String, value: Double?): Reading {
            val time = parseInstant(s?.timestamps?.get(field))
            val points = h.points(key)
            return Reading(
                mw = value,
                time = time,
                stale = isStale(Registry.dataset(key)!!.id, time, data.now),
                changeMw = points.changeOver(180),
            )
        }
        return ConsumptionUiState(
            now = data.now,
            hasData = s != null,
            dataTime = parseInstant(s?.time),
            fetchedAt = data.snapshot?.fetchedAt,
            offline = data.offline,
            refreshing = data.refreshing,
            consumption = reading("sys.consumption", "consumptionMw", s?.consumptionMw),
            boilers = reading("sys.boilers", "boilersMw", s?.boilersMw),
            charging = reading("sys.battery", "batteryMw", s?.batteryMw),
            discharging = reading("sys.batteryDischarge", "batteryDischargeMw", s?.batteryDischargeMw),
            batteryCapacityMw = s?.batteryCapacityMw,
            consumption24h = h.points("sys.consumption"),
            forecast = h.points("fc.consumption"),
            boilers24h = h.points("sys.boilers"),
            charging24h = h.points("sys.battery"),
            discharging24h = h.points("sys.batteryDischarge"),
        )
    }
}

val ConsumptionViewModelFactory = viewModelFactory {
    initializer { ConsumptionViewModel((this[APPLICATION_KEY] as VoimakiikariApp).repository) }
}

private val ConsumptionColor = Color(0xFFE65100)
private val BoilerColor = Color(0xFFD84315)
private val ChargingColor = Color(0xFF2E7D32)
private val DischargingColor = Color(0xFF6A1B9A)

@Composable
fun ConsumptionScreen(
    modifier: Modifier = Modifier,
    viewModel: ConsumptionViewModel = viewModel(factory = ConsumptionViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.hasData) {
        LoadingOrError(state.offline, state.refreshing, viewModel::retry, modifier)
        return
    }
    val locale = currentLocale()
    val mwTemplate = stringResource(R.string.mw_value, "%s")
    val formatMwText: (Double) -> String = {
        mwTemplate.replace("%s", NumberFormat.getIntegerInstance(locale).format(Math.round(it)))
    }
    val from = state.now.minus(Duration.ofHours(24))
    val to = state.now.plus(Duration.ofHours(6))
    val compact by (LocalContext.current.applicationContext as VoimakiikariApp).settings.compactLayout
        .collectAsStateWithLifecycle()
    if (compact) {
        // Compact layout (Options): all readings in one card, two short charts, no scrolling.
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DataHeader(
                title = stringResource(R.string.consumption_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = listOfNotNull(state.consumption, state.boilers, state.charging, state.discharging).any { it.stale },
                onRetry = viewModel::retry,
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    ReadingRow(stringResource(R.string.consumption_now), state.consumption, ConsumptionColor, compact = true)
                    ReadingRow(stringResource(R.string.boiler_load), state.boilers, BoilerColor, compact = true)
                    ReadingRow(stringResource(R.string.battery_charging), state.charging, ChargingColor, compact = true)
                    ReadingRow(stringResource(R.string.battery_discharging), state.discharging, DischargingColor, compact = true)
                }
            }
            Section(stringResource(R.string.consumption)) {
                ValueChart(
                    lines = listOf(
                        ChartLine(state.consumption24h, ConsumptionColor),
                        ChartLine(state.forecast, ConsumptionColor.copy(alpha = 0.6f), dashed = true),
                    ),
                    from = from,
                    to = to,
                    format = formatMwText,
                    height = 120.dp,
                    minRange = 500.0,
                )
            }
            Section(
                stringResource(R.string.boilers_and_batteries),
                stringResource(R.string.tip_boilers) + "\n\n" + stringResource(R.string.tip_batteries),
            ) {
                ValueChart(
                    lines = listOf(
                        ChartLine(state.boilers24h, BoilerColor),
                        ChartLine(state.charging24h, ChargingColor),
                        ChartLine(state.discharging24h, DischargingColor),
                    ),
                    from = from,
                    to = state.now,
                    format = formatMwText,
                    height = 120.dp,
                    minRange = 50.0,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Legend(stringResource(R.string.electric_boilers), BoilerColor)
                    Legend(stringResource(R.string.battery_charging), ChargingColor)
                    Legend(stringResource(R.string.battery_discharging), DischargingColor)
                }
            }
            SourceFooter()
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DataHeader(
                title = stringResource(R.string.consumption_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = listOfNotNull(state.consumption, state.boilers, state.charging, state.discharging).any { it.stale },
                onRetry = viewModel::retry,
            )
        }
        item {
            Section(stringResource(R.string.consumption)) {
                ReadingRow(stringResource(R.string.consumption_now), state.consumption, ConsumptionColor)
                ValueChart(
                    lines = listOf(
                        ChartLine(state.consumption24h, ConsumptionColor, label = stringResource(R.string.measured)),
                        ChartLine(state.forecast, ConsumptionColor.copy(alpha = 0.6f), dashed = true, label = stringResource(R.string.forecast)),
                    ),
                    from = from,
                    to = to,
                    format = formatMwText,
                    minRange = 500.0,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Legend(stringResource(R.string.measured), ConsumptionColor)
                Legend(stringResource(R.string.forecast_dashed), ConsumptionColor.copy(alpha = 0.6f))
            }
        }
        item {
            Section(stringResource(R.string.electric_boilers), stringResource(R.string.tip_boilers)) {
                ReadingRow(stringResource(R.string.boiler_load), state.boilers, BoilerColor)
                ValueChart(
                    lines = listOf(ChartLine(state.boilers24h, BoilerColor)),
                    from = from,
                    to = state.now,
                    format = formatMwText,
                    minRange = 50.0,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item {
            Section(stringResource(R.string.battery_storage), stringResource(R.string.tip_batteries)) {
                ReadingRow(stringResource(R.string.battery_charging), state.charging, ChargingColor)
                ReadingRow(stringResource(R.string.battery_discharging), state.discharging, DischargingColor)
                state.batteryCapacityMw?.let {
                    Text(
                        stringResource(R.string.battery_capacity, formatMw(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ValueChart(
                    lines = listOf(
                        ChartLine(state.charging24h, ChargingColor, label = stringResource(R.string.battery_charging)),
                        ChartLine(state.discharging24h, DischargingColor, label = stringResource(R.string.battery_discharging)),
                    ),
                    from = from,
                    to = state.now,
                    format = formatMwText,
                    minRange = 50.0,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Legend(stringResource(R.string.battery_charging), ChargingColor)
                Legend(stringResource(R.string.battery_discharging), DischargingColor)
            }
        }
        item {
            Text(
                stringResource(R.string.consumption_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { SourceFooter() }
    }
}

@Composable
private fun Section(title: String, tip: String? = null, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TitleWithTip(title, tip, MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ReadingRow(label: String, reading: Reading?, color: Color, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp).weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                reading?.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: stringResource(R.string.no_data),
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = staleAware(reading?.stale ?: false),
            )
            if (!compact) changeText(reading?.changeMw)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
    }
}
