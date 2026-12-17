package fi.voimakiikari.app.domain

import java.time.Instant
import java.time.ZoneId

/** Finnish VAT on electricity since 1 September 2024. */
const val ElectricityVat = 0.255

enum class PriceUnit { EUR_MWH, C_KWH }

/** Converts a €/MWh price for display: c/kWh is €/MWh ÷ 10, and VAT is added on request. */
fun convertPrice(eurMwh: Double, unit: PriceUnit, withVat: Boolean): Double {
    val base = if (unit == PriceUnit.C_KWH) eurMwh / 10 else eurMwh
    return if (withVat) base * (1 + ElectricityVat) else base
}

/** One day-ahead price, in force from [start] to [end] (epoch seconds). */
data class PricePeriod(val start: Long, val end: Long, val eurMwh: Double)

/** One Finnish day of day-ahead prices. [midnight] is in epoch seconds. */
data class PriceDay(val midnight: Long, val periods: List<PricePeriod>) {
    val low: Double? get() = periods.minOfOrNull { it.eurMwh }
    val high: Double? get() = periods.maxOfOrNull { it.eurMwh }

    /** Time-weighted, so mixed 15-minute and hourly data still averages right. */
    val average: Double?
        get() {
            val seconds = periods.sumOf { it.end - it.start }
            if (seconds <= 0) return null
            return periods.sumOf { it.eurMwh * (it.end - it.start) } / seconds
        }

    /** The period that contains [now], if any. */
    fun periodAt(now: Instant): PricePeriod? {
        val s = now.epochSecond
        return periods.firstOrNull { it.start <= s && s < it.end }
    }
}

/**
 * Splits day-ahead prices into today and tomorrow in Finnish time. Each price holds until the
 * next one (15 minutes or an hour); the last one holds for the shortest step seen.
 */
fun priceDays(prices: Points, now: Instant, zone: ZoneId = ZoneId.of("Europe/Helsinki")): Pair<PriceDay, PriceDay> {
    val today = now.atZone(zone).toLocalDate()
    val todayStart = today.atStartOfDay(zone).toEpochSecond()
    val tomorrowStart = today.plusDays(1).atStartOfDay(zone).toEpochSecond()
    val afterStart = today.plusDays(2).atStartOfDay(zone).toEpochSecond()
    var step = 3600L
    if (prices.size > 1) step = (1 until prices.size).minOf { prices.t[it] - prices.t[it - 1] }.coerceAtLeast(60)
    val all = (0 until prices.size).map { i ->
        val start = prices.t[i]
        val end = if (i + 1 < prices.size) minOf(prices.t[i + 1], start + step) else start + step
        PricePeriod(start, end, prices.v[i])
    }
    fun day(from: Long, to: Long) = PriceDay(from, all.filter { it.start in from until to })
    return day(todayStart, tomorrowStart) to day(tomorrowStart, afterStart)
}
