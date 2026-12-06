package fi.voimakiikari.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.voimakiikari.app.R
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.domain.Points
import java.time.Instant
import kotlin.math.abs

/** Title, data time, offline notice with retry, and a progress bar while refreshing. */
@Composable
fun DataHeader(
    title: String,
    dataTime: Instant?,
    fetchedAt: Instant?,
    offline: Boolean,
    refreshing: Boolean,
    anyStale: Boolean,
    onRetry: () -> Unit,
    tip: String? = null,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TitleWithTip(title, tip, MaterialTheme.typography.headlineSmall, Modifier.weight(1f))
            OptionsButton()
        }
        dataTime?.let {
            Text(
                stringResource(R.string.data_time, it.helsinkiClock()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (offline && fetchedAt != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.offline_showing, fetchedAt.helsinkiClock()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
        if (anyStale) {
            Text(
                stringResource(R.string.stale_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

/** Shown before the first snapshot has arrived. */
@Composable
fun LoadingOrError(offline: Boolean, refreshing: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (offline && !refreshing) {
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
fun staleAware(stale: Boolean): Color =
    if (stale) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else MaterialTheme.colorScheme.onSurface

/** "+12 MW / 3 min" style change, or null when there is no change to show. */
@Composable
fun changeText(changeMw: Double?): String? {
    if (changeMw == null) return null
    val sign = when {
        changeMw >= 0.5 -> "+"
        changeMw <= -0.5 -> "−"
        else -> "±"
    }
    return stringResource(R.string.change_per_period, sign + formatMw(abs(changeMw)))
}

@Composable
fun RangeChips(selected: HistoryRange, onSelect: (HistoryRange) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (range in HistoryRange.entries) {
            FilterChip(
                selected = selected == range,
                onClick = { onSelect(range) },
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
}

/** A small line of the last hours, scaled to its own minimum and maximum. */
@Composable
fun Sparkline(points: Points, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val t0 = points.t.first().toFloat()
        val t1 = points.t.last().toFloat().coerceAtLeast(t0 + 1)
        val lo = points.v.min()
        val hi = points.v.max().let { if (it - lo < 1.0) lo + 1.0 else it }
        val path = Path()
        for (i in 0 until points.size) {
            val x = (points.t[i] - t0) / (t1 - t0) * size.width
            val y = ((hi - points.v[i]) / (hi - lo) * size.height).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 1.5.dp.toPx()))
        val lastY = ((hi - points.v.last()) / (hi - lo) * size.height).toFloat()
        drawCircle(color, 2.dp.toPx(), Offset(size.width, lastY))
    }
}
