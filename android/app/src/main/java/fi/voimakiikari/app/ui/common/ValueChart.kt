package fi.voimakiikari.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.voimakiikari.app.domain.Points
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/** One line on a [ValueChart]. Dashed lines are for forecasts. */
class ChartLine(val points: Points, val color: Color, val dashed: Boolean = false, val label: String = "")

/**
 * A line chart for values in any unit. The y range covers the data, widened to [minRange]
 * around its middle, or is fixed by [yMin] and [yMax]. A [band] is shaded, for example the
 * normal frequency range. Each of [thresholds] is a dashed horizontal line in its colour, and
 * the y range always shows it. A [nowLine] is drawn as a dashed vertical line, for charts that
 * reach into the future.
 */
@Composable
fun ValueChart(
    lines: List<ChartLine>,
    from: Instant,
    to: Instant,
    format: (Double) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
    yMin: Double? = null,
    yMax: Double? = null,
    minRange: Double = 1.0,
    band: ClosedFloatingPointRange<Double>? = null,
    thresholds: List<Pair<Double, Color>> = emptyList(),
    nowLine: Instant? = null,
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val bandColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    val t0 = from.epochSecond
    val t1 = max(to.epochSecond, t0 + 1)

    var lo = Double.POSITIVE_INFINITY
    var hi = Double.NEGATIVE_INFINITY
    for (line in lines) {
        for (i in 0 until line.points.size) {
            if (line.points.t[i] < t0 || line.points.t[i] > t1) continue
            lo = min(lo, line.points.v[i])
            hi = max(hi, line.points.v[i])
        }
    }
    if (lo > hi) {
        lo = 0.0
        hi = 1.0
    }
    band?.let {
        lo = min(lo, it.start)
        hi = max(hi, it.endInclusive)
    }
    for ((value, _) in thresholds) {
        lo = min(lo, value)
        hi = max(hi, value)
    }
    if (hi - lo < minRange) {
        val mid = (hi + lo) / 2
        lo = mid - minRange / 2
        hi = mid + minRange / 2
    }
    val pad = (hi - lo) * 0.08
    val bottom = yMin ?: (lo - pad)
    val top = yMax ?: (hi + pad)
    val topLabel = format(top)
    val bottomLabel = format(bottom)
    val fromLabel = from.helsinkiClock()
    val toLabel = to.helsinkiClock()

    val scrub = remember { ScrubState() }
    val markerColor = MaterialTheme.colorScheme.onSurfaceVariant
    val scrubbed = scrub.timeAt(from, to)?.let { t -> scrubRows(lines, t, format) }
    Box(modifier.fillMaxWidth().height(height).scrubbable(scrub)) {
    Canvas(Modifier.matchParentSize()) {
        val style = TextStyle(color = labelColor, fontSize = 10.sp)
        val chartHeight = size.height - 16.dp.toPx()
        fun x(t: Long) = ((t - t0).toDouble() / (t1 - t0) * size.width).toFloat()
        fun y(v: Double) = ((top - v) / (top - bottom) * chartHeight).toFloat()

        band?.let {
            drawRect(bandColor, Offset(0f, y(it.endInclusive)), Size(size.width, y(it.start) - y(it.endInclusive)))
        }
        drawLine(axisColor, Offset(0f, chartHeight), Offset(size.width, chartHeight), strokeWidth = 1.dp.toPx())
        for ((value, color) in thresholds) {
            val ty = y(value)
            if (ty < 0f || ty > chartHeight) continue
            drawLine(
                color,
                Offset(0f, ty),
                Offset(size.width, ty),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
        }

        nowLine?.let {
            val nx = x(it.epochSecond)
            if (nx in 0f..size.width) {
                drawLine(
                    labelColor,
                    Offset(nx, 0f),
                    Offset(nx, chartHeight),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                )
            }
        }

        for (line in lines) {
            val path = Path()
            var started = false
            for (i in 0 until line.points.size) {
                val t = line.points.t[i]
                if (t < t0 || t > t1) continue
                val px = x(t)
                val py = y(line.points.v[i].coerceIn(bottom, top))
                if (started) path.lineTo(px, py) else path.moveTo(px, py)
                started = true
            }
            drawPath(
                path,
                line.color,
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null,
                ),
            )
        }

        drawText(measurer, topLabel, topLeft = Offset(4.dp.toPx(), 0f), style = style)
        val bottomLayout = measurer.measure(bottomLabel, style)
        drawText(bottomLayout, topLeft = Offset(4.dp.toPx(), chartHeight - bottomLayout.size.height))
        drawText(measurer, fromLabel, topLeft = Offset(0f, chartHeight + 2.dp.toPx()), style = style)
        val toLayout = measurer.measure(toLabel, style)
        drawText(toLayout, topLeft = Offset(size.width - toLayout.size.width, chartHeight + 2.dp.toPx()))
        scrubbed?.let { (time, _) -> drawScrubLine(x(time), markerColor, chartHeight) }
    }
    scrubbed?.let { (time, rows) ->
        ScrubTooltip(scrub.xOf(time, from, to), Instant.ofEpochSecond(time), rows, Modifier.matchParentSize())
    }
    }
}

/**
 * The tooltip for a finger at [t]: snapped to the nearest data point of any line, with each
 * line's value at that time (lines without a point within 30 minutes are left out).
 */
internal fun scrubRows(lines: List<ChartLine>, t: Long, format: (Double) -> String): Pair<Long, List<TooltipRow>>? {
    val snapped = lines.mapNotNull { line ->
        line.points.nearestIndex(t).takeIf { it >= 0 }?.let { line.points.t[it] }
    }.minByOrNull { kotlin.math.abs(it - t) } ?: return null
    val rows = lines.mapNotNull { line ->
        val i = line.points.nearestIndex(snapped, maxDistanceSeconds = 30 * 60)
        if (i < 0) null else TooltipRow(line.color, line.label, format(line.points.v[i]))
    }
    return snapped to rows
}
