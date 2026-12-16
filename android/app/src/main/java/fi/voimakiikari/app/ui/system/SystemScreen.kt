package fi.voimakiikari.app.ui.system

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import fi.voimakiikari.app.domain.InertiaLevel
import fi.voimakiikari.app.domain.InertiaLowGws
import fi.voimakiikari.app.domain.InertiaVeryLowGws
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.isStale
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.domain.REGULATION_KEYS
import fi.voimakiikari.app.domain.regulationSeries
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.DataHeader
import fi.voimakiikari.app.ui.common.LiveData
import fi.voimakiikari.app.ui.common.LiveViewModel
import fi.voimakiikari.app.ui.common.LoadingOrError
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.TitleWithTip
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.app.ui.common.staleAware
import fi.voimakiikari.registry.Registry
import java.time.Duration
import java.time.Instant

/** The normal Nordic frequency band. */
val NormalFrequency = fi.voimakiikari.app.domain.NormalFrequencyHz

data class SystemUiState(
    val now: Instant,
    val hasData: Boolean = false,
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    val frequencyHz: Double? = null,
    val frequencyTime: Instant? = null,
    val frequencyStale: Boolean = false,
    val frequency: Points = Points.EMPTY,
    val kineticGws: Double? = null,
    val kineticTime: Instant? = null,
    val kineticStale: Boolean = false,
    val kinetic: Points = Points.EMPTY,
    val regulationUpMw: Double? = null,
    val regulationDownMw: Double? = null,
    val regulationTime: Instant? = null,
    val regulationStale: Boolean = false,
    val regulationUp: Points = Points.EMPTY,
    val regulationDown: Points = Points.EMPTY,
) {
    /** Yellow/red level of the latest inertia value, or null without one. */
    val inertiaLevel: InertiaLevel? get() = kineticGws?.let { fi.voimakiikari.app.domain.inertiaLevel(it) }
}

class SystemViewModel(repository: PowerRepository) : LiveViewModel<SystemUiState>(
    repository,
    historyKeys = listOf("sys.frequency", "sys.kineticEnergy") + REGULATION_KEYS,
    historyRange = HistoryRange.H24,
    initial = SystemUiState(now = Instant.now()),
) {
    override fun build(data: LiveData): SystemUiState {
        val s = data.snapshot?.value
        val fTime = parseInstant(s?.timestamps?.get("frequencyHz"))
        val kTime = parseInstant(s?.timestamps?.get("kineticEnergyGws"))
        val rTime = parseInstant(s?.timestamps?.get("regulationUpMw"))
        return SystemUiState(
            now = data.now,
            hasData = s != null,
            dataTime = parseInstant(s?.time),
            fetchedAt = data.snapshot?.fetchedAt,
            offline = data.offline,
            refreshing = data.refreshing,
            frequencyHz = s?.frequencyHz,
            frequencyTime = fTime,
            frequencyStale = isStale(Registry.dataset("sys.frequency")!!.id, fTime, data.now),
            frequency = data.history.points("sys.frequency"),
            kineticGws = s?.kineticEnergyGws,
            kineticTime = kTime,
            kineticStale = isStale(Registry.dataset("sys.kineticEnergy")!!.id, kTime, data.now),
            kinetic = data.history.points("sys.kineticEnergy"),
            regulationUpMw = s?.regulationUpMw,
            regulationDownMw = s?.regulationDownMw,
            regulationTime = rTime,
            regulationStale = isStale(Registry.dataset("reg.upSA")!!.id, rTime, data.now),
            regulationUp = regulationSeries(data.history.points("reg.upSA"), data.history.points("reg.upDA")),
            regulationDown = regulationSeries(data.history.points("reg.downSA"), data.history.points("reg.downDA")),
        )
    }
}

val SystemViewModelFactory = viewModelFactory {
    initializer { SystemViewModel((this[APPLICATION_KEY] as VoimakiikariApp).repository) }
}

private val FrequencyColor = Color(0xFF00838F)
private val KineticColor = Color(0xFF5E35B1)
/** Yellow and red for the inertia levels, readable on light and dark surfaces. */
@Composable
private fun inertiaYellow(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFFFD54F) else Color(0xFFE0A000)

@Composable
private fun inertiaRed(): Color = MaterialTheme.colorScheme.error

/** The value colour for an inertia [level]: yellow, red, or the usual one when normal or stale. */
@Composable
private fun inertiaColor(level: InertiaLevel?, stale: Boolean): Color = when {
    stale || level == null || level == InertiaLevel.NORMAL -> staleAware(stale)
    level == InertiaLevel.LOW -> inertiaYellow()
    else -> inertiaRed()
}

/** "Low" or "Very low", or null for normal inertia. */
@Composable
private fun inertiaLabel(level: InertiaLevel): String? = when (level) {
    InertiaLevel.NORMAL -> null
    InertiaLevel.LOW -> stringResource(R.string.inertia_low)
    InertiaLevel.VERY_LOW -> stringResource(R.string.inertia_very_low)
}

@Composable
private fun inertiaThresholds(): List<Pair<Double, Color>> =
    listOf(InertiaLowGws to inertiaYellow(), InertiaVeryLowGws to inertiaRed())

private val UpColor = Color(0xFF2E7D32)
private val DownColor = Color(0xFFC62828)

@Composable
fun SystemScreen(
    modifier: Modifier = Modifier,
    viewModel: SystemViewModel = viewModel(factory = SystemViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.hasData) {
        LoadingOrError(state.offline, state.refreshing, viewModel::retry, modifier)
        return
    }
    val locale = currentLocale()
    val compact by (LocalContext.current.applicationContext as VoimakiikariApp).settings.compactLayout
        .collectAsStateWithLifecycle()
    if (compact) {
        CompactSystem(state, locale, viewModel::retry, modifier)
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DataHeader(
                title = stringResource(R.string.system_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = state.frequencyStale || state.kineticStale,
                onRetry = viewModel::retry,
            )
        }
        item {
            val hz = state.frequencyHz
            val outside = hz != null && hz !in NormalFrequency
            ValueCard(
                title = stringResource(R.string.frequency),
                value = hz?.let { String.format(locale, "%.3f Hz", it) },
                valueColor = if (outside && !state.frequencyStale) MaterialTheme.colorScheme.error else staleAware(state.frequencyStale),
                time = state.frequencyTime,
                note = stringResource(R.string.frequency_note),
                tip = stringResource(R.string.tip_frequency),
                chartTitle = stringResource(R.string.last_6_hours),
            ) {
                ValueChart(
                    lines = listOf(ChartLine(state.frequency, FrequencyColor)),
                    from = state.now.minus(Duration.ofHours(6)),
                    to = state.now,
                    format = { String.format(locale, "%.2f Hz", it) },
                    minRange = 0.2,
                    band = NormalFrequency,
                )
            }
        }
        item {
            val level = state.inertiaLevel
            ValueCard(
                title = stringResource(R.string.kinetic_energy),
                value = state.kineticGws?.let { String.format(locale, "%,.0f GWs", it) },
                valueColor = inertiaColor(level, state.kineticStale),
                badge = level?.let { inertiaLabel(it) },
                time = state.kineticTime,
                note = stringResource(R.string.kinetic_energy_note),
                tip = stringResource(R.string.tip_kinetic_energy),
                chartTitle = stringResource(R.string.last_24_hours),
            ) {
                ValueChart(
                    lines = listOf(ChartLine(state.kinetic, KineticColor)),
                    from = state.now.minus(Duration.ofHours(24)),
                    to = state.now,
                    format = { String.format(locale, "%,.0f GWs", it) },
                    minRange = 20.0,
                    thresholds = inertiaThresholds(),
                )
            }
        }
        item { RegulationCard(state, locale) }
        item { SourceFooter() }
    }
}

@Composable
fun ValueCard(
    title: String,
    value: String?,
    valueColor: Color,
    time: Instant?,
    note: String?,
    chartTitle: String,
    tip: String? = null,
    badge: String? = null,
    chart: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            TitleWithTip(title, tip, MaterialTheme.typography.titleMedium)
            Text(
                value ?: stringResource(R.string.no_data),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
            )
            badge?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = valueColor)
            }
            time?.let {
                Text(
                    stringResource(R.string.updated_at, it.helsinkiClock()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            note?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(chartTitle, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            chart()
        }
    }
}

/** Compact layout (Options): both values in one card and two short charts, on one screen. */
@Composable
private fun CompactSystem(state: SystemUiState, locale: java.util.Locale, onRetry: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DataHeader(
            title = stringResource(R.string.system_title),
            dataTime = state.dataTime,
            fetchedAt = state.fetchedAt,
            offline = state.offline,
            refreshing = state.refreshing,
            anyStale = state.frequencyStale || state.kineticStale,
            onRetry = onRetry,
        )
        val hz = state.frequencyHz
        val outside = hz != null && hz !in NormalFrequency
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    TitleWithTip(stringResource(R.string.frequency), stringResource(R.string.tip_frequency), MaterialTheme.typography.labelLarge)
                    Text(
                        hz?.let { String.format(locale, "%.3f Hz", it) } ?: stringResource(R.string.no_data),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (outside && !state.frequencyStale) MaterialTheme.colorScheme.error else staleAware(state.frequencyStale),
                    )
                }
                Column(Modifier.weight(1f)) {
                    TitleWithTip(stringResource(R.string.kinetic_energy), stringResource(R.string.tip_kinetic_energy), MaterialTheme.typography.labelLarge)
                    Text(
                        state.kineticGws?.let { String.format(locale, "%,.0f GWs", it) } ?: stringResource(R.string.no_data),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = inertiaColor(state.inertiaLevel, state.kineticStale),
                    )
                    state.inertiaLevel?.let { inertiaLabel(it) }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = inertiaColor(state.inertiaLevel, state.kineticStale),
                        )
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                TitleWithTip(stringResource(R.string.regulation_title), stringResource(R.string.tip_regulation), MaterialTheme.typography.labelLarge)
                RegulationValues(state, locale)
            }
        }
        CompactChartCard("${stringResource(R.string.frequency)} · ${stringResource(R.string.last_6_hours)}") {
            ValueChart(
                lines = listOf(ChartLine(state.frequency, FrequencyColor)),
                from = state.now.minus(Duration.ofHours(6)),
                to = state.now,
                format = { String.format(locale, "%.2f Hz", it) },
                height = 130.dp,
                minRange = 0.2,
                band = NormalFrequency,
            )
        }
        CompactChartCard("${stringResource(R.string.kinetic_energy)} · ${stringResource(R.string.last_24_hours)}") {
            ValueChart(
                lines = listOf(ChartLine(state.kinetic, KineticColor)),
                from = state.now.minus(Duration.ofHours(24)),
                to = state.now,
                format = { String.format(locale, "%,.0f GWs", it) },
                height = 130.dp,
                minRange = 20.0,
                thresholds = inertiaThresholds(),
            )
        }
        SourceFooter()
    }
}

@Composable
private fun CompactChartCard(title: String, chart: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
            chart()
        }
    }
}

@Composable
private fun RegulationValues(state: SystemUiState, locale: java.util.Locale) {
    val mw = { v: Double? -> v?.let { String.format(locale, "%,.0f MW", it) } ?: "–" }
    Row {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.regulation_up), style = MaterialTheme.typography.labelMedium, color = UpColor)
            Text(
                mw(state.regulationUpMw),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = staleAware(state.regulationStale),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.regulation_down), style = MaterialTheme.typography.labelMedium, color = DownColor)
            Text(
                mw(state.regulationDownMw),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = staleAware(state.regulationStale),
            )
        }
    }
}

/** Activated mFRR balancing regulation: latest quarter hour and the last 24 hours. */
@Composable
private fun RegulationCard(state: SystemUiState, locale: java.util.Locale) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            TitleWithTip(stringResource(R.string.regulation_title), stringResource(R.string.tip_regulation), MaterialTheme.typography.titleMedium)
            RegulationValues(state, locale)
            state.regulationTime?.let {
                Text(
                    stringResource(R.string.regulation_quarter, it.helsinkiClock(), it.plus(Duration.ofMinutes(15)).helsinkiClock()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.last_24_hours),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            val up = stringResource(R.string.regulation_up)
            val down = stringResource(R.string.regulation_down)
            ValueChart(
                lines = listOf(ChartLine(state.regulationUp, UpColor, label = up), ChartLine(state.regulationDown, DownColor, label = down)),
                from = state.now.minus(Duration.ofHours(24)),
                to = state.now,
                format = { String.format(locale, "%,.0f MW", it) },
                yMin = 0.0,
                minRange = 50.0,
            )
            Row(Modifier.padding(top = 4.dp)) {
                Text("● $up", style = MaterialTheme.typography.labelSmall, color = UpColor, modifier = Modifier.padding(end = 12.dp))
                Text("● $down", style = MaterialTheme.typography.labelSmall, color = DownColor)
            }
        }
    }
}
