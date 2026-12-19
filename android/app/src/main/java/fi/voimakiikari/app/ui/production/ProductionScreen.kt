package fi.voimakiikari.app.ui.production

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.items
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
import fi.voimakiikari.app.domain.ProductionRow
import fi.voimakiikari.app.domain.ForecastRange
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.seriesKey
import fi.voimakiikari.app.ui.common.DataHeader
import fi.voimakiikari.app.ui.common.TitleWithTip
import fi.voimakiikari.app.ui.common.LoadingOrError
import fi.voimakiikari.app.ui.common.RangeChips
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.Sparkline
import fi.voimakiikari.app.ui.common.changeText
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.app.ui.common.staleAware
import fi.voimakiikari.app.ui.transfers.parseBorderColor
import fi.voimakiikari.registry.ProductionType
import fi.voimakiikari.registry.Registry
import java.text.NumberFormat

val ProductionViewModelFactory = viewModelFactory {
    initializer { ProductionViewModel((this[APPLICATION_KEY] as VoimakiikariApp).repository) }
}

@Composable
fun ProductionType.localName(): String = if (currentLocale().language == "fi") nameFi else nameEn

@Composable
fun ProductionScreen(
    modifier: Modifier = Modifier,
    viewModel: ProductionViewModel = viewModel(factory = ProductionViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.hasData) {
        LoadingOrError(state.offline, state.refreshing, viewModel::retry, modifier)
        return
    }
    val colors = Registry.productionTypes.associate { it.seriesKey() to parseBorderColor(it.color) }
    val compact by (LocalContext.current.applicationContext as VoimakiikariApp).settings.compactLayout
        .collectAsStateWithLifecycle()
    // The production type whose graph is shown enlarged, if any.
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    state.summary.rows.firstOrNull { it.type.key == detailKey }?.let { row ->
        ProductionDetailDialog(row, state, viewModel::selectRange, onClose = { detailKey = null })
    }
    if (compact) {
        // Compact layout (Options): everything on one screen, the chart legend lists each type.
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DataHeader(
                title = stringResource(R.string.production_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = state.summary.rows.any { it.stale } || state.reactors.any { it.stale },
                onRetry = viewModel::retry,
            )
            SummaryCard(state, compact = true)
            MixCard(state, colors, viewModel::selectRange, compact = true, onOpenType = { detailKey = it })
            if (state.reactors.isNotEmpty()) ReactorsCard(state, viewModel::selectReactorRange, compact = true)
            OutagesCard(state)
            SourceFooter(Modifier.padding(top = 0.dp))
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
                title = stringResource(R.string.production_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = state.summary.rows.any { it.stale } || state.reactors.any { it.stale },
                onRetry = viewModel::retry,
            )
        }
        item { SummaryCard(state) }
        items(state.summary.rows, key = { it.type.key }) { row ->
            ProductionRowCard(row, state.windForecast.takeIf { row.type.key == "wind" }) { detailKey = row.type.key }
        }
        item { MixCard(state, colors, viewModel::selectRange) }
        if (state.reactors.isNotEmpty()) {
            item { ReactorsCard(state, viewModel::selectReactorRange) }
        }
        item { OutagesCard(state) }
        item {
            Text(
                stringResource(R.string.solar_estimate_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { SourceFooter() }
    }
}

@Composable
private fun SummaryCard(state: ProductionUiState, compact: Boolean = false) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sum_of_types), style = MaterialTheme.typography.labelLarge)
                Text(
                    state.summary.totalMw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: "–",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Column(Modifier.weight(1f)) {
                TitleWithTip(stringResource(R.string.fossil_free), stringResource(R.string.tip_fossil_free), MaterialTheme.typography.labelLarge)
                Text(
                    state.summary.fossilFreePct?.let { stringResource(R.string.percent_value, formatMw(it)) } ?: "–",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            state.summary.windOfCapacityPct?.let { pct ->
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wind_of_capacity), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.percent_value, formatMw(pct)), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
    }
}

@Composable
private fun ProductionRowCard(row: ProductionRow, forecast: ForecastRange?, onOpen: () -> Unit) {
    val color = parseBorderColor(row.type.color)
    val valueColor = staleAware(row.stale)
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                    Text(
                        row.type.localName(),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        row.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: stringResource(R.string.no_data),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = valueColor,
                    )
                    row.sharePct?.let {
                        Text(
                            stringResource(R.string.percent_value, formatMw(it)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, bottom = 2.dp),
                        )
                    }
                }
                val details = listOfNotNull(
                    changeText(row.changeMw),
                    if (row.dayMinMw != null && row.dayMaxMw != null) {
                        stringResource(R.string.day_range, formatMw(row.dayMinMw), formatMw(row.dayMaxMw))
                    } else {
                        null
                    },
                )
                if (details.isNotEmpty()) {
                    Text(
                        details.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                forecast?.let {
                    Text(
                        stringResource(
                            R.string.wind_forecast_range,
                            ProductionUiState.FORECAST_HOURS.toInt(),
                            formatMw(it.minMw),
                            formatMw(it.maxMw),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Sparkline(row.sparkline, color, Modifier.width(88.dp).height(36.dp))
        }
    }
}

/**
 * The reactors on one line chart with its own range, then each reactor's latest output and its
 * time; the note names the sources.
 */
@Composable
private fun ReactorsCard(state: ProductionUiState, onRange: (HistoryRange) -> Unit, compact: Boolean = false) {
    val rows = state.reactors
    val mwTemplate = stringResource(R.string.mw_value, "%s")
    val nf = NumberFormat.getIntegerInstance(currentLocale())
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
        ) {
            Text(stringResource(R.string.reactors_title), style = MaterialTheme.typography.titleMedium)
            RangeChips(state.reactorRange, onRange)
            val lines = rows.map { row ->
                ChartLine(
                    state.reactorSeries[row.reactor.code] ?: Points.EMPTY,
                    parseBorderColor(row.reactor.color),
                    label = row.reactor.name,
                )
            }
            if (lines.all { it.points.size == 0 }) {
                Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
            } else {
                ValueChart(
                    lines = lines,
                    from = state.reactorFrom,
                    to = state.now,
                    format = { mwTemplate.replace("%s", nf.format(Math.round(it))) },
                    height = if (compact) 160.dp else 240.dp,
                    yMin = 0.0,
                )
            }
            for (row in rows) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(parseBorderColor(row.reactor.color)))
                    Text(
                        row.reactor.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp).weight(1f),
                    )
                    row.time?.let {
                        Text(
                            stringResource(R.string.reactor_time, it.helsinkiClock()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    Text(
                        row.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: "–",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = staleAware(row.stale),
                    )
                }
                // On its own line under the name, so a long note never squeezes the name.
                state.reactorOutages[row.reactor.code]?.takeIf { it.end != null }?.let { o ->
                    Text(
                        reactorOutageText(o, state.now),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (o.planned == false) OutageRed else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(start = 18.dp),
                    )
                }
            }
            if (!compact) {
                val loviisa = rows.any { it.reactor.code.startsWith("LO") }
                Text(
                    stringResource(R.string.reactors_note) +
                        if (loviisa) " " + stringResource(R.string.reactors_note_loviisa) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MixCard(
    state: ProductionUiState,
    colors: Map<String, Color>,
    onRange: (HistoryRange) -> Unit,
    compact: Boolean = false,
    onOpenType: (String) -> Unit = {},
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 16.dp)) {
            Text(stringResource(R.string.production_mix_title), style = MaterialTheme.typography.titleMedium)
            RangeChips(state.range, onRange)
            if (state.stacked.times.isEmpty()) {
                Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
            } else {
                StackedAreaChart(
                    state.stacked,
                    colors,
                    state.chartFrom,
                    state.now,
                    labels = Registry.productionTypes.associate { it.seriesKey() to it.localName() },
                    height = if (compact) 180.dp else 240.dp,
                )
                if (compact) {
                    CompactLegend(state, colors, onOpenType)
                } else {
                    // One line per type, top of the stack first, with its current output.
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val byKey = state.summary.rows.associateBy { it.type.key }
                        for (type in Registry.productionTypes.reversed()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(colors[type.seriesKey()] ?: Color.Gray))
                                Text(
                                    type.localName(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                                )
                                Text(
                                    byKey[type.key]?.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: "–",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Two columns of types with their current output, for the compact layout. */
@Composable
private fun CompactLegend(state: ProductionUiState, colors: Map<String, Color>, onOpenType: (String) -> Unit) {
    val byKey = state.summary.rows.associateBy { it.type.key }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (pair in Registry.productionTypes.reversed().chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (type in pair) {
                    val row = byKey[type.key]
                    Row(
                        Modifier.weight(1f).clickable { onOpenType(type.key) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors[type.seriesKey()] ?: Color.Gray))
                        Text(
                            type.localName(),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp).weight(1f),
                        )
                        Text(
                            row?.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: "–",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = staleAware(row?.stale ?: false),
                        )
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}
