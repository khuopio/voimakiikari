package fi.voimakiikari.app.ui.transfers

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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.voimakiikari.app.domain.ChartSeries
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.ScrubState
import fi.voimakiikari.app.ui.common.ScrubTooltip
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.drawScrubLine
import fi.voimakiikari.app.ui.common.scrubRows
import fi.voimakiikari.app.ui.common.scrubbable
import java.text.NumberFormat
import kotlin.math.abs
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.helsinkiClock
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/**
 * All borders on one chart with a shared zero line. When [isolated] is set, only that
 * border is drawn. The x axis runs from [from] to [to].
 */
@Composable
fun HistoryChart(
    series: List<ChartSeries>,
    colors: Map<String, Color>,
    isolated: String?,
    from: Instant,
    to: Instant,
    modifier: Modifier = Modifier,
    labels: Map<String, String> = emptyMap(),
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val shown = series.filter { isolated == null || it.code == isolated }

    var lo = 0.0
    var hi = 0.0
    shown.forEach { s ->
        s.values.forEach { v ->
            if (v != null) {
                lo = min(lo, v)
                hi = max(hi, v)
            }
        }
    }
    if (hi - lo < 1.0) {
        hi += 100.0
        lo -= 100.0
    }
    val hiLabel = formatMw(hi) + " MW"
    val loLabel = formatMw(lo) + " MW"
    val fromLabel = from.helsinkiClock()
    val toLabel = to.helsinkiClock()

    val scrub = remember { ScrubState() }
    val markerColor = MaterialTheme.colorScheme.onSurfaceVariant
    val nf = NumberFormat.getIntegerInstance(currentLocale())
    val lines = shown.map { s ->
        val keep = s.values.indices.filter { s.values[it] != null }
        ChartLine(
            Points(LongArray(keep.size) { s.times[keep[it]] }, DoubleArray(keep.size) { s.values[keep[it]]!! }),
            colors[s.code] ?: Color.Gray,
            label = labels[s.code] ?: s.code,
        )
    }
    // Signed: positive is export from Finland.
    val scrubbed = scrub.timeAt(from, to)?.let { t ->
        scrubRows(lines, t) { v -> (if (v > 0.5) "+" else if (v < -0.5) "−" else "") + nf.format(Math.round(abs(v))) + " MW" }
    }
    Box(modifier.fillMaxWidth().height(220.dp).scrubbable(scrub)) {
    Canvas(Modifier.matchParentSize()) {
        val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
        val bottomPad = 16.dp.toPx()
        val chartHeight = size.height - bottomPad
        val t0 = from.epochSecond.toDouble()
        val t1 = max(to.epochSecond.toDouble(), t0 + 1)

        fun x(t: Long) = ((t - t0) / (t1 - t0) * size.width).toFloat()
        fun y(v: Double) = ((hi - v) / (hi - lo) * chartHeight).toFloat()

        // Shared zero line.
        drawLine(axisColor, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.dp.toPx())

        for (s in shown) {
            val color = colors[s.code] ?: Color.Gray
            val path = Path()
            var penDown = false
            for (i in s.times.indices) {
                val v = s.values[i]
                val t = s.times[i]
                if (v == null || t < t0) {
                    penDown = false
                    continue
                }
                if (penDown) path.lineTo(x(t), y(v)) else path.moveTo(x(t), y(v))
                penDown = true
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }

        drawText(measurer, hiLabel, topLeft = Offset(4.dp.toPx(), 0f), style = labelStyle)
        val loLayout = measurer.measure(loLabel, labelStyle)
        drawText(loLayout, topLeft = Offset(4.dp.toPx(), chartHeight - loLayout.size.height))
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
