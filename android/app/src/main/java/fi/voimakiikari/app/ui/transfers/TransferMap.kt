package fi.voimakiikari.app.ui.transfers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.voimakiikari.app.R
import fi.voimakiikari.app.domain.BorderState
import fi.voimakiikari.app.domain.FlowDirection
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.localName
import fi.voimakiikari.registry.LinkType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Positions on the schematic, as fractions of the canvas width and height. */
private object Nodes {
    val finland = Offset(0.62f, 0.50f)
    val aland = Offset(0.38f, 0.74f)
    val position = mapOf(
        "SE1" to Offset(0.30f, 0.20f),
        "SE3" to Offset(0.12f, 0.60f),
        "EE" to Offset(0.66f, 0.92f),
        "NO" to Offset(0.62f, 0.07f),
        "RU" to Offset(0.94f, 0.50f),
    )
}

private class MapNode(val label: String, val at: Offset, val radius: Float)

/**
 * A schematic of Finland and its neighbours with one arrow per link. Arrow width follows
 * the flow in MW and the arrow points the way power flows. AC links are solid, DC cables
 * dashed, stale or missing flows grey.
 */
@Composable
fun TransferMap(borders: List<BorderState>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val textColor = MaterialTheme.colorScheme.onSurface
    val nodeColor = MaterialTheme.colorScheme.surfaceVariant
    val fiColor = MaterialTheme.colorScheme.primaryContainer
    val grey = MaterialTheme.colorScheme.outline
    val finland = stringResource(R.string.finland)
    val aland = stringResource(R.string.aland)
    val names = borders.associate { it.border.code to it.border.localName() }
    val mwLabels = borders.associate { it.border.code to it.mw?.let { mw -> formatMw(abs(mw)) } }

    Canvas(modifier.fillMaxWidth().aspectRatio(1.1f)) {
        val unit = min(size.width, size.height)
        fun at(f: Offset) = Offset(f.x * size.width, f.y * size.height)

        val fi = MapNode(finland, at(Nodes.finland), unit * 0.13f)
        val ax = MapNode(aland, at(Nodes.aland), unit * 0.055f)
        val neighbours = Nodes.position.mapValues { (code, p) ->
            MapNode(names[code] ?: code, at(p), unit * 0.07f)
        }

        for (state in borders) {
            val code = state.border.code
            val (from, to) = when (code) {
                // Positive Åland flow is from Åland to Sweden (SE3).
                "AX_SE" -> ax to (neighbours["SE3"] ?: continue)
                else -> fi to (neighbours[code] ?: continue)
            }
            val color = when {
                state.mw == null || state.stale || state.border.linkType == LinkType.NONE -> grey
                else -> parseBorderColor(state.border.color)
            }
            drawLink(
                from = from,
                to = to,
                mw = state.mw,
                direction = state.direction,
                dashed = state.border.linkType == LinkType.DC,
                color = color,
                label = mwLabels[code]?.let { "$it MW" },
                measurer = measurer,
                textColor = textColor,
            )
        }

        drawNode(fi, fiColor, textColor, measurer, bold = true)
        drawNode(ax, nodeColor, textColor, measurer)
        neighbours.values.forEach { drawNode(it, nodeColor, textColor, measurer) }
    }
}

private fun DrawScope.drawNode(
    node: MapNode,
    fill: Color,
    textColor: Color,
    measurer: TextMeasurer,
    bold: Boolean = false,
) {
    drawCircle(fill, node.radius, node.at)
    val style = TextStyle(
        color = textColor,
        fontSize = if (bold) 14.sp else 11.sp,
        fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null,
    )
    val layout = measurer.measure(node.label, style)
    val below = node.at.y + node.radius + 2.dp.toPx()
    val y = if (below + layout.size.height > size.height) node.at.y - node.radius - layout.size.height else below
    val x = (node.at.x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
    drawText(layout, topLeft = Offset(x, y))
}

private fun DrawScope.drawLink(
    from: MapNode,
    to: MapNode,
    mw: Double?,
    direction: FlowDirection,
    dashed: Boolean,
    color: Color,
    label: String?,
    measurer: TextMeasurer,
    textColor: Color,
) {
    val dx = to.at.x - from.at.x
    val dy = to.at.y - from.at.y
    val length = hypot(dx, dy)
    if (length == 0f) return
    val ux = dx / length
    val uy = dy / length
    val start = Offset(from.at.x + ux * from.radius, from.at.y + uy * from.radius)
    val end = Offset(to.at.x - ux * to.radius, to.at.y - uy * to.radius)

    // 2 dp at zero, growing to 12 dp at 2,000 MW.
    val magnitude = (abs(mw ?: 0.0) / 2000.0).coerceIn(0.0, 1.0).toFloat()
    val width = 2.dp.toPx() + magnitude * 10.dp.toPx()
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = width,
        cap = StrokeCap.Round,
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 8.dp.toPx())) else null,
    )

    val mid = Offset((start.x + end.x) / 2, (start.y + end.y) / 2)
    if (direction != FlowDirection.NONE) {
        // Export points from the first node to the second.
        val angle = atan2(uy, ux) + if (direction == FlowDirection.EXPORT) 0f else Math.PI.toFloat()
        val headLength = 10.dp.toPx() + width
        val tip = Offset(mid.x + cos(angle) * headLength / 2, mid.y + sin(angle) * headLength / 2)
        val spread = 0.5f
        val head = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x - cos(angle - spread) * headLength, tip.y - sin(angle - spread) * headLength)
            lineTo(tip.x - cos(angle + spread) * headLength, tip.y - sin(angle + spread) * headLength)
            close()
        }
        drawPath(head, color)
    }

    if (label != null) {
        val layout = measurer.measure(label, TextStyle(color = textColor, fontSize = 11.sp))
        // Put the label beside the line, on the side away from the arrow.
        val offset = 8.dp.toPx() + width / 2
        val nx = -uy
        val ny = ux
        val x = (mid.x + nx * offset - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
        val y = (mid.y + ny * offset - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height)
        drawText(layout, topLeft = Offset(x, y))
    }
}
