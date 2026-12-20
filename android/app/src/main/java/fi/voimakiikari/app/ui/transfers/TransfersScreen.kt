package fi.voimakiikari.app.ui.transfers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fi.voimakiikari.app.R
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.domain.BorderState
import fi.voimakiikari.app.domain.FlowDirection
import fi.voimakiikari.app.domain.NetPosition
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.TitleWithTip
import fi.voimakiikari.app.ui.common.OptionsButton
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.app.ui.common.localName
import fi.voimakiikari.registry.LinkType
import java.time.Duration
import kotlin.math.abs

val TransfersViewModelFactory = viewModelFactory {
    initializer {
        val app = this[APPLICATION_KEY] as VoimakiikariApp
        TransfersViewModel(app.repository)
    }
}

@Composable
fun TransfersScreen(
    modifier: Modifier = Modifier,
    viewModel: TransfersViewModel = viewModel(factory = TransfersViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TransfersContent(
        state = state,
        onRetry = viewModel::retry,
        onRange = viewModel::selectRange,
        onLegend = viewModel::toggleIsolated,
        modifier = modifier,
    )
}

@Composable
fun TransfersContent(
    state: TransfersUiState,
    onRetry: () -> Unit,
    onRange: (HistoryRange) -> Unit,
    onLegend: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.hasData) {
        EmptyState(state, onRetry, modifier)
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Header(state, onRetry) }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    TransferMap(state.borders)
                    Text(
                        stringResource(R.string.map_legend),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { HistoryCard(state, onRange, onLegend) }
        state.net?.let { net -> item { NetPositionCard(net) } }
        items(state.activeBorders, key = { it.border.code }) { BorderCard(it, state.borderOutages[it.border.code].orEmpty(), state.now) }
        if (state.quietBorders.isNotEmpty()) {
            item { QuietRow(state.quietBorders) }
        }
        state.transmission?.let { groups -> item { TransmissionCard(groups, state.now) } }
        item { SourceFooter() }
    }
}

@Composable
private fun EmptyState(state: TransfersUiState, onRetry: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.offline && !state.refreshing) {
            Text(stringResource(R.string.error_no_data), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        } else {
            CircularProgressIndicator()
            Text(stringResource(R.string.loading), Modifier.padding(top = 12.dp))
        }
        SourceFooter(Modifier.padding(top = 24.dp))
    }
}

@Composable
private fun Header(state: TransfersUiState, onRetry: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TitleWithTip(
                stringResource(R.string.transfers_title),
                stringResource(R.string.tip_transfers),
                MaterialTheme.typography.headlineSmall,
                Modifier.weight(1f),
            )
            OptionsButton()
        }
        state.dataTime?.let {
            Text(
                stringResource(R.string.data_time, it.helsinkiClock()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.offline && state.fetchedAt != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.offline_showing, state.fetchedAt.helsinkiClock()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
        if (state.borders.any { it.stale }) {
            Text(
                stringResource(R.string.stale_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.refreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
}

@Composable
private fun valueColor(stale: Boolean): Color =
    if (stale) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else MaterialTheme.colorScheme.onSurface

@Composable
private fun NetPositionCard(net: NetPosition) {
    val color = valueColor(net.stale)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            val title = when (net.direction) {
                FlowDirection.EXPORT -> R.string.net_export
                FlowDirection.IMPORT -> R.string.net_import
                FlowDirection.NONE -> R.string.net_balanced
            }
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = color)
            Text(
                stringResource(R.string.mw_value, formatMw(abs(net.mw))),
                style = MaterialTheme.typography.headlineMedium,
                color = color,
            )
            net.shareOfConsumptionPct?.let {
                Text(
                    stringResource(R.string.share_of_consumption, formatMw(it)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun BorderCard(state: BorderState, outages: List<fi.voimakiikari.app.data.TransmissionOutage> = emptyList(), now: java.time.Instant = java.time.Instant.now()) {
    val name = state.border.localName()
    val color = valueColor(state.stale)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(12.dp).clip(CircleShape)
                        .background(parseBorderColor(state.border.color)),
                )
                Text(
                    name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                Text(
                    stringResource(
                        when (state.border.linkType) {
                            LinkType.AC -> R.string.link_ac
                            LinkType.DC -> R.string.link_dc
                            LinkType.NONE -> R.string.link_none
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val mw = state.mw
            Text(
                if (mw == null) stringResource(R.string.no_data) else stringResource(R.string.mw_value, formatMw(abs(mw))),
                style = MaterialTheme.typography.headlineSmall,
                color = color,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (mw != null) {
                Text(
                    when (state.direction) {
                        FlowDirection.EXPORT -> stringResource(R.string.export_to, name)
                        FlowDirection.IMPORT -> stringResource(R.string.import_from, name)
                        FlowDirection.NONE -> stringResource(R.string.no_flow)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = color,
                )
            }
            if (state.hasCapacity || state.border.linkMw != null) CapacityBar(state)
            state.time?.let {
                Text(
                    stringResource(R.string.updated_at, it.helsinkiClock()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            for (o in outages) {
                borderOutageText(o, now)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = if (o.planned == false) fi.voimakiikari.app.ui.production.OutageRed else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * Flow against the link's size. The bar's centre is zero, import fills to the left and export
 * to the right. Below it is what Fingrid still offers for intraday trade, as text only: that
 * figure is what is left after the day-ahead market, so the flow is often larger.
 */
@Composable
private fun CapacityBar(state: BorderState) {
    val link = state.border.linkMw
    val exportCap = state.exportCapMw
    val importCap = state.importCapMw
    val showIntraday = state.hasCapacity && !state.capStale && (exportCap != null || importCap != null)
    if (link == null && !showIntraday) return
    val mw = state.mw ?: 0.0
    val fraction = (state.linkUse ?: 0.0).toFloat()
    val fill = if (state.stale) {
        MaterialTheme.colorScheme.outline
    } else {
        parseBorderColor(state.border.color)
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(Modifier.padding(top = 8.dp)) {
        if (link != null) {
            Row(
                Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(track),
            ) {
                // Left half: import.
                Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.End) {
                    if (mw < 0 && fraction > 0f) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(fill))
                    }
                }
                Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                // Right half: export.
                Row(Modifier.weight(1f).fillMaxHeight()) {
                    if (mw > 0 && fraction > 0f) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(fill))
                    }
                }
            }
            Text(
                stringResource(R.string.link_capacity, formatMw(link.toDouble())),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (showIntraday) {
            Text(
                stringResource(
                    R.string.capacity_line,
                    exportCap?.let { formatMw(it) } ?: "–",
                    importCap?.let { formatMw(it) } ?: "–",
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QuietRow(quiet: List<BorderState>) {
    val names = quiet.map { it.border.localName() }.joinToString(", ")
    Text(
        stringResource(R.string.quiet_borders, names),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun HistoryCard(
    state: TransfersUiState,
    onRange: (HistoryRange) -> Unit,
    onLegend: (String) -> Unit,
) {
    val colors = state.borders.associate { it.border.code to parseBorderColor(it.border.color) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.history_title), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (range in HistoryRange.entries) {
                    FilterChip(
                        selected = state.range == range,
                        onClick = { onRange(range) },
                        label = {
                            Text(
                                stringResource(
                                    when (range) {
                                        HistoryRange.H6 -> R.string.range_6h
                                        HistoryRange.H24 -> R.string.range_24h
                                        HistoryRange.D7 -> R.string.range_7d
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            if (state.chart.isEmpty()) {
                Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
            } else {
                HistoryChart(
                    series = state.chart,
                    colors = colors,
                    isolated = state.isolated,
                    from = state.now.minus(Duration.ofHours(state.range.hours)),
                    to = state.now,
                    labels = state.borders.associate { it.border.code to it.border.localName() },
                )
                Spacer(Modifier.height(8.dp))
                // Two series names per row, in columns of equal width so they line up and the
                // names have room.
                val shown = state.borders.map { it.border }.filter { b -> state.chart.any { it.code == b.code } }
                val perRow = 2
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in shown.chunked(perRow)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (slot in 0 until perRow) {
                                val border = row.getOrNull(slot)
                                if (border == null) {
                                    Spacer(Modifier.weight(1f))
                                    continue
                                }
                                FilterChip(
                                    selected = state.isolated == border.code,
                                    onClick = { onLegend(border.code) },
                                    label = { Text(border.localName(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = {
                                        Box(
                                            Modifier.size(10.dp).clip(CircleShape)
                                                .background(colors[border.code] ?: Color.Gray),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.history_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

internal fun parseBorderColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
