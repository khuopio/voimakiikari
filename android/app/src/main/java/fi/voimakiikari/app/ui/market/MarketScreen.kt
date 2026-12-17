package fi.voimakiikari.app.ui.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fi.voimakiikari.app.R
import fi.voimakiikari.app.VoimakiikariApp
import fi.voimakiikari.app.data.HistoryRange
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.PriceDay
import fi.voimakiikari.app.domain.PriceUnit
import fi.voimakiikari.app.domain.convertPrice
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.domain.priceDays
import fi.voimakiikari.app.ui.common.ChartLine
import fi.voimakiikari.app.ui.common.DataHeader
import fi.voimakiikari.app.ui.common.LiveData
import fi.voimakiikari.app.ui.common.LiveViewModel
import fi.voimakiikari.app.ui.common.LoadingOrError
import fi.voimakiikari.app.ui.common.ScrubState
import fi.voimakiikari.app.ui.common.SourceFooter
import fi.voimakiikari.app.ui.common.TitleWithTip
import fi.voimakiikari.app.ui.common.ValueChart
import fi.voimakiikari.app.ui.common.currentLocale
import fi.voimakiikari.app.ui.common.formatMw
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.app.ui.common.localName
import fi.voimakiikari.app.ui.common.scrubbable
import fi.voimakiikari.app.ui.transfers.parseBorderColor
import fi.voimakiikari.registry.Border
import fi.voimakiikari.registry.Registry
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val DAY_AHEAD_KEY = "price.dayAhead"
private const val FCRN_UP_KEY = "price.imbalance421"
private const val FCRN_DOWN_KEY = "price.imbalance420"

/** Borders with intraday capacity series. */
private val CapacityBorders: List<Border> = Registry.borders.filter { it.exportCapId != null || it.importCapId != null }
private fun capKey(border: Border, dir: String) = "cap.${border.code}.$dir"

data class BorderCapacity(val border: Border, val export: Points, val import: Points)

data class MarketUiState(
    val now: Instant,
    val hasData: Boolean = false,
    val dataTime: Instant? = null,
    val fetchedAt: Instant? = null,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    /** ENTSO-E feed state from the server: ok, failing or not_configured. */
    val entsoeState: String? = null,
    val today: PriceDay? = null,
    val tomorrow: PriceDay? = null,
    val dayAheadNowEurMwh: Double? = null,
    val fcrnUpEurMwh: Double? = null,
    val fcrnDownEurMwh: Double? = null,
    val fcrnTime: Instant? = null,
    val fcrnUp: Points = Points.EMPTY,
    val fcrnDown: Points = Points.EMPTY,
    val capacity: List<BorderCapacity> = emptyList(),
) {
    val hasPrices: Boolean get() = !today?.periods.isNullOrEmpty() || !tomorrow?.periods.isNullOrEmpty()
}

class MarketViewModel(repository: PowerRepository) : LiveViewModel<MarketUiState>(
    repository,
    historyKeys = listOf(DAY_AHEAD_KEY, FCRN_UP_KEY, FCRN_DOWN_KEY) +
        CapacityBorders.flatMap { listOf(capKey(it, "export"), capKey(it, "import")) },
    // 24 h back; the server adds 48 h ahead, which covers tomorrow's prices and capacities.
    historyRange = HistoryRange.H24,
    initial = MarketUiState(now = Instant.now()),
) {
    override fun build(data: LiveData): MarketUiState {
        val s = data.snapshot?.value
        val (today, tomorrow) = priceDays(data.history.points(DAY_AHEAD_KEY), data.now)
        return MarketUiState(
            now = data.now,
            hasData = s != null,
            dataTime = parseInstant(s?.time),
            fetchedAt = data.snapshot?.fetchedAt,
            offline = data.offline,
            refreshing = data.refreshing,
            entsoeState = s?.serverStatus?.entsoe?.state,
            today = today,
            tomorrow = tomorrow,
            dayAheadNowEurMwh = today.periodAt(data.now)?.eurMwh ?: s?.prices?.dayAheadEurMwh,
            fcrnUpEurMwh = s?.prices?.imbalance421?.eurMwh,
            fcrnDownEurMwh = s?.prices?.imbalance420?.eurMwh,
            fcrnTime = parseInstant(s?.prices?.imbalance421?.t ?: s?.prices?.imbalance420?.t),
            fcrnUp = data.history.points(FCRN_UP_KEY),
            fcrnDown = data.history.points(FCRN_DOWN_KEY),
            capacity = CapacityBorders.map { b ->
                // Fingrid publishes some directions as negative numbers; show magnitudes.
                BorderCapacity(b, data.history.points(capKey(b, "export")).abs(), data.history.points(capKey(b, "import")).abs())
            },
        )
    }
}

private fun Points.abs(): Points = Points(t, DoubleArray(size) { kotlin.math.abs(v[it]) })

val MarketViewModelFactory = viewModelFactory {
    initializer { MarketViewModel((this[APPLICATION_KEY] as VoimakiikariApp).repository) }
}

private val UpColor = Color(0xFF2E7D32)
private val DownColor = Color(0xFFC62828)
private val NowColor = Color(0xFFE08E00)

/** Formats €/MWh prices in the chosen unit, with or without VAT. */
private class PriceFormat(val unit: PriceUnit, val vat: Boolean, val unitLabel: String, val locale: Locale) {
    val decimals = if (unit == PriceUnit.C_KWH) 2 else 1
    fun convert(eurMwh: Double) = convertPrice(eurMwh, unit, vat)
    fun number(value: Double, digits: Int = decimals) = String.format(locale, "%,.${digits}f", value)
    fun price(eurMwh: Double?) = eurMwh?.let { "${number(convert(it))} $unitLabel" } ?: "–"
}

@Composable
fun MarketScreen(
    modifier: Modifier = Modifier,
    viewModel: MarketViewModel = viewModel(factory = MarketViewModelFactory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.hasData) {
        LoadingOrError(state.offline, state.refreshing, viewModel::retry, modifier)
        return
    }
    val settings = (LocalContext.current.applicationContext as VoimakiikariApp).settings
    val cents by settings.priceInCents.collectAsStateWithLifecycle()
    val vat by settings.priceWithVat.collectAsStateWithLifecycle()
    val unit = if (cents) PriceUnit.C_KWH else PriceUnit.EUR_MWH
    val format = PriceFormat(
        unit,
        vat,
        stringResource(if (cents) R.string.unit_c_kwh else R.string.unit_eur_mwh),
        currentLocale(),
    )
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DataHeader(
                title = stringResource(R.string.market_title),
                dataTime = state.dataTime,
                fetchedAt = state.fetchedAt,
                offline = state.offline,
                refreshing = state.refreshing,
                anyStale = false,
                onRetry = viewModel::retry,
            )
        }
        item {
            DayAheadCard(
                state,
                format,
                onCents = settings::setPriceInCents,
                onVat = settings::setPriceWithVat,
            )
        }
        item { FcrnCard(state, format) }
        item { CapacityCard(state) }
        item { SourceFooter() }
    }
}

@Composable
private fun DayAheadCard(state: MarketUiState, format: PriceFormat, onCents: (Boolean) -> Unit, onVat: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.day_ahead_title), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                FilterChip(
                    selected = format.unit == PriceUnit.C_KWH,
                    onClick = { onCents(true) },
                    label = { Text(stringResource(R.string.unit_c_kwh)) },
                )
                FilterChip(
                    selected = format.unit == PriceUnit.EUR_MWH,
                    onClick = { onCents(false) },
                    label = { Text(stringResource(R.string.unit_eur_mwh)) },
                )
                FilterChip(
                    selected = format.vat,
                    onClick = { onVat(!format.vat) },
                    label = { Text(stringResource(R.string.with_vat)) },
                )
            }
            if (!state.hasPrices) {
                Text(
                    stringResource(if (state.entsoeState == "failing") R.string.day_ahead_failing else R.string.day_ahead_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .background(Color(0x2EF9A825), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                )
            } else {
                val today = state.today!!
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    PriceStat(stringResource(R.string.day_ahead_now), format.price(state.dayAheadNowEurMwh), NowColor, Modifier.weight(1f))
                    PriceStat(stringResource(R.string.day_ahead_low), format.price(today.low), null, Modifier.weight(1f))
                    PriceStat(stringResource(R.string.day_ahead_high), format.price(today.high), null, Modifier.weight(1f))
                    PriceStat(stringResource(R.string.day_ahead_average), format.price(today.average), null, Modifier.weight(1f))
                }
                Text(
                    stringResource(R.string.day_ahead_today),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                PriceBars(today, state.now, format)
                Text(
                    stringResource(R.string.day_ahead_tomorrow),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                val tomorrow = state.tomorrow
                if (tomorrow != null && tomorrow.periods.isNotEmpty()) {
                    PriceBars(tomorrow, state.now, format)
                    Text(
                        "${stringResource(R.string.day_ahead_low)} ${format.price(tomorrow.low)} · " +
                            "${stringResource(R.string.day_ahead_high)} ${format.price(tomorrow.high)} · " +
                            "${stringResource(R.string.day_ahead_average)} ${format.price(tomorrow.average)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(R.string.tomorrow_pending),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                stringResource(R.string.price_source),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PriceStat(label: String, value: String, color: Color?, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = color ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * One day's prices as bars, one per period: past ones faded, the current one orange. Touching
 * or sliding over the bars shows that period's price below them.
 */
@Composable
private fun PriceBars(day: PriceDay, now: Instant, format: PriceFormat) {
    val measurer = rememberTextMeasurer()
    val barColor = MaterialTheme.colorScheme.primary
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val scrub = remember { ScrubState() }
    val nowS = now.epochSecond
    val periods = day.periods
    val span = max(periods.last().end - day.midnight, 3600L)
    val values = periods.map { format.convert(it.eurMwh) }
    val lo = min(0.0, values.min())
    val hi = max(if (format.unit == PriceUnit.C_KWH) 0.1 else 1.0, values.max()) * 1.08
    val step = niceStep((hi - lo) / 4)
    val ticks = generateSequence(ceil(lo / step) * step) { it + step }.takeWhile { it <= hi }.toList()
    val tickLabels = ticks.map { format.number(it, if (step < 1) 1 else 0) }
    val leftPad = 36.dp
    val leftPx = with(LocalDensity.current) { leftPad.toPx() }

    val touched = scrub.x?.let { x ->
        val w = scrub.width.toFloat()
        val left = leftPx
        if (w <= left) null else {
            val t = day.midnight + ((x - left) / (w - left)).coerceIn(0f, 1f) * span
            periods.firstOrNull { it.start <= t && t < it.end } ?: periods.last()
        }
    }
    val shown = touched ?: day.periodAt(now)

    Box(Modifier.fillMaxWidth().height(180.dp).scrubbable(scrub)) {
        Canvas(Modifier.matchParentSize()) {
            val style = TextStyle(color = labelColor, fontSize = 10.sp)
            val left = leftPad.toPx()
            val chartHeight = size.height - 16.dp.toPx()
            fun x(s: Long) = left + ((s - day.midnight).toFloat() / span) * (size.width - left)
            fun y(v: Double) = ((hi - v) / (hi - lo) * chartHeight).toFloat()

            ticks.forEachIndexed { i, v ->
                drawLine(axisColor.copy(alpha = 0.4f), Offset(left, y(v)), Offset(size.width, y(v)), strokeWidth = 1f)
                val layout = measurer.measure(tickLabels[i], style)
                drawText(layout, topLeft = Offset(left - layout.size.width - 4.dp.toPx(), y(v) - layout.size.height / 2))
            }
            periods.forEachIndexed { i, p ->
                val v = values[i]
                val x0 = x(p.start) + 0.5f
                val w = max(1f, x(p.end) - x(p.start) - 1f)
                val top = min(y(v), y(0.0))
                val h = max(1f, abs(y(v) - y(0.0)))
                val color = when {
                    p === touched -> barColor
                    p.start <= nowS && nowS < p.end -> NowColor
                    p.end <= nowS -> barColor.copy(alpha = 0.35f)
                    else -> barColor.copy(alpha = 0.7f)
                }
                drawRect(color, Offset(x0, top), Size(w, h))
            }
            drawLine(axisColor, Offset(left, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.dp.toPx())
            for (h in 0..21 step 3) {
                val label = "%02d".format(h)
                val layout = measurer.measure(label, style)
                val cx = x(day.midnight + h * 3600L)
                drawText(layout, topLeft = Offset(cx - layout.size.width / 2, chartHeight + 2.dp.toPx()))
            }
        }
    }
    Text(
        shown?.let {
            stringResource(
                R.string.price_period,
                Instant.ofEpochSecond(it.start).helsinkiClock(),
                Instant.ofEpochSecond(it.end).helsinkiClock(),
                format.price(it.eurMwh),
            )
        } ?: stringResource(R.string.price_tap_hint),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (shown != null) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.padding(top = 2.dp),
    )
}

/** 1, 2 or 5 times a power of ten, at least [raw]. */
private fun niceStep(raw: Double): Double {
    if (raw <= 0) return 1.0
    val mag = 10.0.pow(floor(log10(raw)))
    return listOf(1.0, 2.0, 5.0, 10.0).map { it * mag }.first { it >= raw }
}

@Composable
private fun FcrnCard(state: MarketUiState, format: PriceFormat) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            TitleWithTip(stringResource(R.string.fcrn_title), stringResource(R.string.tip_fcrn), MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                PriceStat(stringResource(R.string.fcrn_up), format.price(state.fcrnUpEurMwh), UpColor, Modifier.weight(1f))
                PriceStat(stringResource(R.string.fcrn_down), format.price(state.fcrnDownEurMwh), DownColor, Modifier.weight(1f))
            }
            state.fcrnTime?.let {
                Text(
                    stringResource(R.string.updated_at, it.helsinkiClock()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.last_24_hours),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            val up = stringResource(R.string.fcrn_up)
            val down = stringResource(R.string.fcrn_down)
            val convert = { p: Points -> Points(p.t, DoubleArray(p.size) { format.convert(p.v[it]) }) }
            ValueChart(
                lines = listOf(
                    ChartLine(convert(state.fcrnUp), UpColor, label = up),
                    ChartLine(convert(state.fcrnDown), DownColor, label = down),
                ),
                from = state.now.minus(Duration.ofHours(24)),
                to = state.now,
                format = { "${format.number(it, if (format.unit == PriceUnit.C_KWH) 1 else 0)} ${format.unitLabel}" },
                minRange = if (format.unit == PriceUnit.C_KWH) 1.0 else 10.0,
            )
            Row(Modifier.padding(top = 4.dp)) {
                Text("● $up", style = MaterialTheme.typography.labelSmall, color = UpColor, modifier = Modifier.padding(end = 12.dp))
                Text("● $down", style = MaterialTheme.typography.labelSmall, color = DownColor)
            }
        }
    }
}

@Composable
private fun CapacityCard(state: MarketUiState) {
    val locale = currentLocale()
    val from = state.now.minus(Duration.ofHours(6))
    val to = state.now.plus(Duration.ofHours(24))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            TitleWithTip(stringResource(R.string.capacity_title), stringResource(R.string.tip_capacity), MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.next_24_hours),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val export = stringResource(R.string.cap_export)
            val import = stringResource(R.string.cap_import)
            for (c in state.capacity) {
                val color = parseBorderColor(c.border.color)
                val mw = { v: Double? -> v?.let { "${formatMw(it)} MW" } ?: "–" }
                val nowS = state.now.epochSecond
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    Text("● ", color = color, style = MaterialTheme.typography.labelLarge)
                    Text(c.border.localName(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    stringResource(
                        R.string.cap_now,
                        mw(c.export.valueAt(nowS, 15 * 60)),
                        mw(c.import.valueAt(nowS, 15 * 60)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ValueChart(
                    lines = listOf(
                        ChartLine(c.export, color, label = export),
                        ChartLine(c.import, color.copy(alpha = 0.6f), dashed = true, label = import),
                    ),
                    from = from,
                    to = to,
                    format = { String.format(locale, "%,.0f MW", it) },
                    height = 120.dp,
                    yMin = 0.0,
                    minRange = 100.0,
                    nowLine = state.now,
                )
            }
        }
    }
}
