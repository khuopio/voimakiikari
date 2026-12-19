package fi.voimakiikari.app.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import fi.voimakiikari.app.ui.production.OutageAlertCard
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.domain.Metric
import fi.voimakiikari.app.domain.ProductionSummary
import fi.voimakiikari.app.ui.common.DataHeader
import fi.voimakiikari.app.ui.common.InfoTip
import fi.voimakiikari.app.ui.common.LoadingOrError
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.changeText
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.staleAware
import fi.voimakiikari.app.ui.production.localName
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.seriesKey
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.registry.Registry
import fi.voimakiikari.app.ui.transfers.parseBorderColor
import java.time.Duration
import kotlin.math.abs

val StatusViewModelFactory = viewModelFactory {
    initializer { StatusViewModel((this[APPLICATION_KEY] as VoimakiikariApp).repository) }
}

private val ConsumptionColor = Color(0xFFE65100)
private val ProductionColor = Color(0xFF1565C0)

@Composable
fun StatusScreen(
    onOpenProduction: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StatusViewModel = viewModel(factory = StatusViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val summary = state.summary
    if (!state.hasData || summary == null) {
        LoadingOrError(state.offline, state.refreshing, viewModel::retry, modifier)
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DataHeader(
                title = stringResource(R.string.status_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = summary.consumption.stale || summary.production.stale || summary.netImport.stale,
                onRetry = viewModel::retry,
                tip = stringResource(R.string.tip_status),
            )
        }
        item { GridStateBanner(summary.gridState, summary.gridStateStale) }
        if (state.outageAlerts.isNotEmpty()) {
            item { OutageAlertCard(state.outageAlerts, state.now, onOpenProduction) }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    MetricRow(stringResource(R.string.consumption), summary.consumption, ConsumptionColor)
                    HorizontalDivider()
                    MetricRow(stringResource(R.string.production), summary.production, ProductionColor)
                    HorizontalDivider()
                    val net = summary.netImport
                    val netLabel = if ((net.mw ?: 0.0) < 0) R.string.net_export else R.string.net_import
                    MetricRow(
                        stringResource(netLabel),
                        net.copy(mw = net.mw?.let { abs(it) }),
                        Color(0xFF6A1B9A),
                    )
                }
            }
        }
        state.production?.let { production -> item { ProductionList(production, onOpenProduction) } }
        item {
            ChartCard(
                title = stringResource(R.string.chart_consumption_production),
                lines = listOf(
                    ChartLine(state.consumption6h, ConsumptionColor, label = stringResource(R.string.consumption)),
                    ChartLine(state.production6h, ProductionColor, label = stringResource(R.string.production)),
                ),
                legend = listOf(
                    stringResource(R.string.consumption) to ConsumptionColor,
                    stringResource(R.string.production) to ProductionColor,
                ),
                now = state.now,
            )
        }
        item {
            val types = Registry.productionTypes
            ChartCard(
                title = stringResource(R.string.chart_production_by_type),
                lines = types.map { ChartLine(state.byType6h[it.seriesKey()] ?: Points.EMPTY, parseBorderColor(it.color), label = it.localName()) },
                legend = types.map { it.localName() to parseBorderColor(it.color) },
                now = state.now,
            )
        }
        item { SourceFooter() }
    }
}

@Composable
private fun GridStateBanner(state: String?, stale: Boolean) {
    val (label, color) = when (state) {
        "normal" -> R.string.grid_normal to Color(0xFF2E7D32)
        "endangered" -> R.string.grid_endangered to Color(0xFFF9A825)
        "disturbance" -> R.string.grid_disturbance to Color(0xFFEF6C00)
        "blackout" -> R.string.grid_blackout to Color(0xFFC62828)
        "restoring" -> R.string.grid_restoring to Color(0xFF1565C0)
        else -> R.string.grid_unknown to Color(0xFF757575)
    }
    val background = if (stale) Color(0xFF757575) else color
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = background, contentColor = Color.White),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.grid_state_label, stringResource(label)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp).weight(1f),
            )
            InfoTip(
                stringResource(R.string.grid_state_tip_title),
                stringResource(R.string.tip_grid_state),
                Modifier.padding(end = 6.dp),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun MetricRow(label: String, metric: Metric, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                metric.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: stringResource(R.string.no_data),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = staleAware(metric.stale),
            )
            changeText(metric.changeMw)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ProductionList(production: ProductionSummary, onOpenProduction: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.production_by_type), style = MaterialTheme.typography.titleMedium)
            for (row in production.rows) {
                if (row.mw == null) continue
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(width = 4.dp, height = 16.dp).clip(RoundedCornerShape(2.dp))
                            .background(parseBorderColor(row.type.color)),
                    )
                    Text(
                        row.type.localName(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp).weight(1f),
                    )
                    Text(
                        stringResource(R.string.mw_value, formatMw(row.mw)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = staleAware(row.stale),
                    )
                    Text(
                        row.sharePct?.let { stringResource(R.string.percent_value, formatMw(it)) } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            TextButton(onClick = onOpenProduction, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.show_all_production))
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, lines: List<ChartLine>, legend: List<Pair<String, Color>>, now: java.time.Instant) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (lines.all { it.points.size == 0 }) {
                Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
            } else {
                val mw = stringResource(R.string.mw_value, "%s")
                val locale = currentLocale()
                ValueChart(
                    lines = lines,
                    from = now.minus(Duration.ofHours(6)),
                    to = now,
                    format = { mw.replace("%s", java.text.NumberFormat.getIntegerInstance(locale).format(Math.round(it))) },
                    height = 200.dp,
                    minRange = 200.0,
                )
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((label, color) in legend) Legend(label, color)
                }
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
