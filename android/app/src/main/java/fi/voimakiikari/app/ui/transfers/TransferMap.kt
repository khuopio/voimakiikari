package fi.voimakiikari.app.ui.transfers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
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
import kotlin.math.roundToInt
import kotlin.math.sin

private class MapColors(
    val sea: Color,
    val land: Color,
    val finland: Color,
    val outline: Color,
    val leader: Color,
    val label: Color,
    val inactive: Color,
)

@Composable
private fun mapColors(): MapColors {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) {
        MapColors(
            sea = Color(0xFF16232F), land = Color(0xFF2B2F34), finland = Color(0xFF3B424B),
            outline = Color(0xFF5C6670), leader = Color(0x99B0BEC5), label = Color(0x66FFFFFF),
            inactive = Color(0xFF78828C),
        )
    } else {
        MapColors(
            sea = Color(0xFFD3E4F1), land = Color(0xFFEDEDE8), finland = Color(0xFFFFFFFF),
            outline = Color(0xFFA3AEB8), leader = Color(0x99546E7A), label = Color(0x55000000),
            inactive = Color(0xFF9AA4AD),
        )
    }
}

/**
 * Cross-border flows on an outline map. Each link is drawn where it really crosses the border;
 * its width follows the MW and its arrow points the way power flows. AC links are solid, DC
 * cables dashed, and missing or stale values grey. A value chip per border sits in the
 * neighbouring country or sea, joined to its link by a thin leader line.
 */
/** Borders left off the map. Russia has carried no power since 2022; it stays in the history chart. */
private val HiddenOnMap = setOf("RU")

@Composable
fun TransferMap(allBorders: List<BorderState>, modifier: Modifier = Modifier) {
    val borders = allBorders.filter { it.border.code !in HiddenOnMap }
    val context = LocalContext.current
    val shapes = remember { MapBase.load(context) }
    val colors = mapColors()
    val measurer = rememberTextMeasurer()
    val finlandLabel = stringResource(R.string.finland)
    val linkColors = borders.associate { state ->
        state.border.code to when {
            state.mw == null || state.stale || state.border.linkType == LinkType.NONE -> colors.inactive
            else -> parseBorderColor(state.border.color)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(MapProjection.aspect)
            .clip(RoundedCornerShape(12.dp))
            .clipToBounds(),
    ) {
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val w = size.width
                val h = size.height
                val paths = shapes.map { shape ->
                    val path = Path()
                    for (i in shape.lon.indices) {
                        val x = MapProjection.x(shape.lon[i].toDouble(), w)
                        val y = MapProjection.y(shape.lat[i].toDouble(), h)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    shape.kind to path
                }
                val finlandText = measurer.measure(
                    finlandLabel,
                    TextStyle(color = colors.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp),
                )
                onDrawBehind {
                    drawRect(colors.sea)
                    for ((kind, path) in paths) {
                        val fill = when (kind) {
                            "FI", "AX" -> colors.finland
                            "LAKE" -> colors.sea
                            else -> colors.land
                        }
                        drawPath(path, fill)
                        drawPath(path, colors.outline, style = Stroke(width = 0.7.dp.toPx()))
                    }
                    drawText(
                        finlandText,
                        topLeft = Offset(
                            MapProjection.x(26.4, w) - finlandText.size.width / 2f,
                            MapProjection.y(63.6, h) - finlandText.size.height / 2f,
                        ),
                    )
                    for (state in borders) {
                        val geo = LinkGeography[state.border.code] ?: continue
                        drawLink(state, geo, linkColors[state.border.code] ?: colors.inactive, colors.leader)
                    }
                }
            },
        )
        ChipLayout(borders, Modifier.fillMaxSize())
    }
}

private fun DrawScope.point(p: Pair<Double, Double>) =
    Offset(MapProjection.x(p.first, size.width), MapProjection.y(p.second, size.height))

private fun DrawScope.drawLink(state: BorderState, geo: LinkGeo, color: Color, leaderColor: Color) {
    val from = point(geo.from)
    val to = point(geo.to)
    val mid = Offset((from.x + to.x) / 2, (from.y + to.y) / 2)

    // Leader line from the chip to the link, under everything else.
    drawLine(leaderColor, point(geo.label), mid, strokeWidth = 1.dp.toPx())

    val magnitude = (abs(state.mw ?: 0.0) / 1500.0).coerceIn(0.0, 1.0).toFloat()
    val width = 3.dp.toPx() + magnitude * 7.dp.toPx()
    val direction = state.direction
    val (tail, head) = if (direction == FlowDirection.IMPORT) to to from else from to to
    val length = hypot(head.x - tail.x, head.y - tail.y)
    if (length == 0f) return
    val angle = atan2(head.y - tail.y, head.x - tail.x)
    val headLength = if (direction == FlowDirection.NONE) 0f else (width * 1.6f + 6.dp.toPx()).coerceAtMost(length * 0.6f)
    val shaftEnd = Offset(head.x - cos(angle) * headLength * 0.8f, head.y - sin(angle) * headLength * 0.8f)

    // A white casing keeps the link readable over coastlines.
    drawLine(Color.White.copy(alpha = 0.7f), tail, shaftEnd, strokeWidth = width + 2.dp.toPx(), cap = StrokeCap.Round)
    drawLine(
        color,
        tail,
        shaftEnd,
        strokeWidth = width,
        cap = if (state.border.linkType == LinkType.DC) StrokeCap.Butt else StrokeCap.Round,
        pathEffect = if (state.border.linkType == LinkType.DC) {
            PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 3.dp.toPx()))
        } else {
            null
        },
    )
    if (direction != FlowDirection.NONE) {
        val spread = 0.55f
        val arrow = Path().apply {
            moveTo(head.x, head.y)
            lineTo(head.x - cos(angle - spread) * headLength, head.y - sin(angle - spread) * headLength)
            lineTo(head.x - cos(angle + spread) * headLength, head.y - sin(angle + spread) * headLength)
            close()
        }
        drawPath(arrow, color)
    }
}

/** Places each border's chip centred on its label position, kept inside the map. */
@Composable
private fun ChipLayout(borders: List<BorderState>, modifier: Modifier) {
    val placed = borders.filter { LinkGeography.containsKey(it.border.code) }
    Layout(
        content = { placed.forEach { FlowChip(it) } },
        modifier = modifier,
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val loose = Constraints(maxWidth = w, maxHeight = h)
        val placeables = measurables.map { it.measure(loose) }
        layout(w, h) {
            placeables.forEachIndexed { i, p ->
                val label = LinkGeography.getValue(placed[i].border.code).label
                val cx = MapProjection.x(label.first, w.toFloat())
                val cy = MapProjection.y(label.second, h.toFloat())
                val x = (cx - p.width / 2f).roundToInt().coerceIn(0, (w - p.width).coerceAtLeast(0))
                val y = (cy - p.height / 2f).roundToInt().coerceIn(0, (h - p.height).coerceAtLeast(0))
                p.place(x, y)
            }
        }
    }
}

@Composable
private fun FlowChip(state: BorderState) {
    val mw = state.mw
    val valueColor = if (state.stale) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val status = when {
        state.border.linkType == LinkType.NONE && state.direction == FlowDirection.NONE ->
            stringResource(R.string.link_none)
        mw == null -> stringResource(R.string.no_data)
        state.direction == FlowDirection.EXPORT -> stringResource(R.string.flow_export_short)
        state.direction == FlowDirection.IMPORT -> stringResource(R.string.flow_import_short)
        else -> stringResource(R.string.no_flow)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(parseBorderColor(state.border.color)))
                Text(
                    state.border.localName(),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            Text(
                if (mw == null) "–" else stringResource(R.string.mw_value, formatMw(abs(mw))),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
            )
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
