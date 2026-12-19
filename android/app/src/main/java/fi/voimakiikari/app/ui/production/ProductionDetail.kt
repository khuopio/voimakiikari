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
import java.time.Duration
import androidx.compose.ui.graphics.Color
import fi.voimakiikari.app.domain.WIND_FORECAST_KEY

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
                // Wind also shows Fingrid's forecast, reaching into the coming hours.
                val isWind = row.type.key == "wind"
                if (isWind) {
                    state.windForecast?.let {
                        Text(
                            stringResource(
                                R.string.wind_forecast_range,
                                ProductionUiState.FORECAST_HOURS.toInt(),
                                formatMw(it.minMw),
                                formatMw(it.maxMw),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                RangeChips(state.range, onRange)
                val points = (state.series[row.type.seriesKey()] ?: Points.EMPTY).until(state.now.epochSecond)
                val forecast = if (isWind) state.series[WIND_FORECAST_KEY] ?: Points.EMPTY else Points.EMPTY
                val forecastColor = color.copy(alpha = 0.6f)
                if (points.t.isEmpty() && forecast.t.isEmpty()) {
                    Text(stringResource(R.string.history_empty), Modifier.padding(vertical = 24.dp))
                } else {
                    val measured = stringResource(R.string.measured)
                    val forecastLabel = stringResource(R.string.forecast)
                    ValueChart(
                        lines = listOfNotNull(
                            ChartLine(points, color, label = if (isWind) measured else name),
                            if (isWind) ChartLine(forecast, forecastColor, dashed = true, label = forecastLabel) else null,
                        ),
                        from = state.chartFrom,
                        to = if (isWind) state.now.plus(Duration.ofHours(ProductionUiState.FORECAST_HOURS)) else state.now,
                        format = { mwTemplate.replace("%s", nf.format(Math.round(it))) },
                        height = 320.dp,
                        yMin = if (isWind) 0.0 else null,
                        minRange = 50.0,
                        nowLine = if (isWind) state.now else null,
                    )
                    if (isWind) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot(measured, color)
                            LegendDot(stringResource(R.string.forecast_dashed), forecastColor)
                        }
                    }
                }
                SourceFooter()
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
    }
}
