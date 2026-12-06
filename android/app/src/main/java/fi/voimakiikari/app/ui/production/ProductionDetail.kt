package fi.voimakiikari.app.ui.production

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.voimakiikari.app.R
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.ProductionRow
import fi.voimakiikari.app.domain.seriesKey
import fi.voimakiikari.app.ui.common.AppIcons
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.RangeChips
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.changeText
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.staleAware
import fi.voimakiikari.app.ui.transfers.parseBorderColor
import java.text.NumberFormat

/** One production type's graph, full screen, opened by tapping its card on the Production page. */
@Composable
fun ProductionDetailDialog(
    row: ProductionRow,
    state: ProductionUiState,
    onRange: (HistoryRange) -> Unit,
    onClose: () -> Unit,
) {
    val color = parseBorderColor(row.type.color)
    val name = row.type.localName()
    val nf = NumberFormat.getIntegerInstance(currentLocale())
    val mwTemplate = stringResource(R.string.mw_value, "%s")
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(AppIcons.Back, contentDescription = stringResource(R.string.back)) }
                    Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                    Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        row.mw?.let { stringResource(R.string.mw_value, formatMw(it)) } ?: stringResource(R.string.no_data),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = staleAware(row.stale),
                    )
                    row.sharePct?.let {
                        Text(
                            stringResource(R.string.percent_value, formatMw(it)),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RangeChips(state.range, onRange)
                val points = state.series[row.type.seriesKey()] ?: Points.EMPTY
                if (points.t.isEmpty()) {
                    Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
                } else {
                    ValueChart(
                        lines = listOf(ChartLine(points, color, label = name)),
                        from = state.chartFrom,
                        to = state.now,
                        format = { mwTemplate.replace("%s", nf.format(Math.round(it))) },
                        height = 320.dp,
                        minRange = 50.0,
                    )
                }
                SourceFooter()
            }
        }
    }
}
