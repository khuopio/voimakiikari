package fi.voimakiikari.app.ui.production

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.Stacked
import fi.voimakiikari.app.ui.common.ScrubState
import fi.voimakiikari.app.ui.common.ScrubTooltip
import fi.voimakiikari.app.ui.common.TooltipRow
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.drawScrubLine
import fi.voimakiikari.app.ui.common.scrubbable
import java.text.NumberFormat
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.helsinkiClock
import java.time.Instant
import kotlin.math.max

/** Production types stacked bottom to top in [Stacked.keys] order. */
@Composable
fun StackedAreaChart(
    stacked: Stacked,
    colors: Map<String, Color>,
    from: Instant,
    to: Instant,
    modifier: Modifier = Modifier,
    labels: Map<String, String> = emptyMap(),
    height: androidx.compose.ui.unit.Dp = 240.dp,
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val top = max(stacked.max, 1.0) * 1.05
    val topLabel = formatMw(top) + " MW"
    val fromLabel = from.helsinkiClock()
    val toLabel = to.helsinkiClock()

    val scrub = remember { ScrubState() }
    val markerColor = MaterialTheme.colorScheme.onSurfaceVariant
    val nf = NumberFormat.getIntegerInstance(currentLocale())
    // The tooltip lists each type's own output (not the stacked height), top layer first, then the sum.
    val scrubbed = scrub.timeAt(from, to)?.let { t ->
        val i = Points(stacked.times, DoubleArray(stacked.times.size)).nearestIndex(t)
        if (i < 0) return@let null
        val rows = stacked.keys.indices.reversed().map { layer ->
            val below = if (layer == 0) 0.0 else stacked.tops[layer - 1][i]
            val key = stacked.keys[layer]
            TooltipRow(colors[key] ?: Color.Gray, labels[key] ?: key, nf.format(Math.round(stacked.tops[layer][i] - below)) + " MW")
        }
        stacked.times[i] to rows
    }
    Box(modifier.fillMaxWidth().height(height).scrubbable(scrub)) {
    Canvas(Modifier.matchParentSize()) {
        val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
        val chartHeight = size.height - 16.dp.toPx()
        val t0 = from.epochSecond.toDouble()
        val t1 = max(to.epochSecond.toDouble(), t0 + 1)
        fun x(t: Long) = ((t - t0) / (t1 - t0) * size.width).toFloat()
        fun y(v: Double) = ((top - v) / top * chartHeight).toFloat()

        val times = stacked.times
        if (times.isNotEmpty()) {
            for (layer in stacked.keys.indices) {
                val upper = stacked.tops[layer]
                val lower = if (layer == 0) null else stacked.tops[layer - 1]
                val path = Path()
                for (i in times.indices) {
                    if (i == 0) path.moveTo(x(times[i]), y(upper[i])) else path.lineTo(x(times[i]), y(upper[i]))
                }
                for (i in times.indices.reversed()) {
                    path.lineTo(x(times[i]), y(lower?.get(i) ?: 0.0))
                }
                path.close()
                drawPath(path, colors[stacked.keys[layer]] ?: Color.Gray)
            }
        }
        drawLine(axisColor, Offset(0f, chartHeight), Offset(size.width, chartHeight), strokeWidth = 1.dp.toPx())
        drawText(measurer, topLabel, topLeft = Offset(4.dp.toPx(), 0f), style = labelStyle)
        drawText(measurer, fromLabel, topLeft = Offset(0f, chartHeight + 2.dp.toPx()), style = labelStyle)
        val toLayout = measurer.measure(toLabel, labelStyle)
        drawText(toLayout, topLeft = Offset(size.width - toLayout.size.width, chartHeight + 2.dp.toPx()))
        scrubbed?.let { (time, _) -> drawScrubLine(x(time), markerColor, chartHeight) }
    }
    scrubbed?.let { (time, rows) ->
        ScrubTooltip(scrub.xOf(time, from, to), Instant.ofEpochSecond(time), rows, Modifier.matchParentSize())
    }
    }
}
