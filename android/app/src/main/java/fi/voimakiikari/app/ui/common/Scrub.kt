package fi.voimakiikari.app.ui.common

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlin.math.roundToInt

/** Where a finger is on a chart, in pixels from its left edge, or null when no finger is down. */
@Stable
class ScrubState {
    var x by mutableStateOf<Float?>(null)
    var width by mutableIntStateOf(0)

    /** The time under the finger on an axis from [from] to [to]. */
    fun timeAt(from: Instant, to: Instant): Long? {
        val px = x ?: return null
        if (width <= 0) return null
        val t0 = from.epochSecond
        val t1 = maxOf(to.epochSecond, t0 + 1)
        return t0 + ((px / width).coerceIn(0f, 1f) * (t1 - t0)).toLong()
    }

    /** Pixel position of [epochSecond] on the same axis. */
    fun xOf(epochSecond: Long, from: Instant, to: Instant): Float {
        val t0 = from.epochSecond
        val t1 = maxOf(to.epochSecond, t0 + 1)
        return ((epochSecond - t0).toFloat() / (t1 - t0) * width).coerceIn(0f, width.toFloat())
    }
}

/**
 * Touching or sliding a finger sideways over the chart moves the marker; lifting it hides
 * the marker. Vertical movement still scrolls the screen.
 */
fun Modifier.scrubbable(state: ScrubState): Modifier = this
    .onSizeChanged { state.width = it.width }
    .pointerInput(state) {
        detectTapGestures(onPress = { offset ->
            state.x = offset.x
            tryAwaitRelease()
            state.x = null
        })
    }
    .pointerInput(state) {
        detectHorizontalDragGestures(
            onDragStart = { state.x = it.x },
            onDragEnd = { state.x = null },
            onDragCancel = { state.x = null },
        ) { change, _ ->
            change.consume()
            state.x = change.position.x.coerceIn(0f, state.width.toFloat())
        }
    }

/** The vertical marker line at [x]. */
fun DrawScope.drawScrubLine(x: Float, color: Color, bottom: Float = size.height) {
    drawLine(color, Offset(x, 0f), Offset(x, bottom), strokeWidth = 1.dp.toPx())
}

/** One line in the tooltip: a colour dot, a name and a formatted value. */
class TooltipRow(val color: Color, val label: String, val value: String)

/**
 * The tooltip for the marker at [x]: the time in Finnish time and one row per series.
 * It sits beside the finger, on whichever side has room.
 */
@Composable
fun ScrubTooltip(x: Float, time: Instant, rows: List<TooltipRow>, modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier,
        content = {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 3.dp,
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(time.helsinkiDateClock(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    for (row in rows) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(row.color))
                            if (row.label.isNotEmpty()) {
                                Text(
                                    row.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    modifier = Modifier.padding(start = 4.dp, end = 8.dp),
                                )
                            }
                            Text(
                                row.value,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(start = if (row.label.isEmpty()) 4.dp else 0.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val gap = 12.dp.roundToPx()
        val p = measurables.first().measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        val right = x.roundToInt() + gap
        val left = x.roundToInt() - gap - p.width
        val px = when {
            right + p.width <= constraints.maxWidth -> right
            left >= 0 -> left
            else -> (constraints.maxWidth - p.width).coerceAtLeast(0)
        }
        layout(constraints.maxWidth, constraints.maxHeight) { p.place(px, 0) }
    }
}
