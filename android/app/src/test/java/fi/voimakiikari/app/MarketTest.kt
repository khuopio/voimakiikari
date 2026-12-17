package fi.voimakiikari.app

import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.PriceUnit
import fi.voimakiikari.app.domain.convertPrice
import fi.voimakiikari.app.domain.priceDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MarketTest {
    private fun p(vararg pairs: Pair<Long, Double>) =
        Points(pairs.map { it.first }.toLongArray(), pairs.map { it.second }.toDoubleArray())

    @Test
    fun convertsToCentsAndAddsVat() {
        assertEquals(10.0, convertPrice(100.0, PriceUnit.C_KWH, false), 1e-9)
        assertEquals(12.55, convertPrice(100.0, PriceUnit.C_KWH, true), 1e-9)
        assertEquals(125.5, convertPrice(100.0, PriceUnit.EUR_MWH, true), 1e-9)
    }

    @Test
    fun splitsTodayAndTomorrowInFinnishTime() {
        // 2026-12-17 00:00 in Helsinki (UTC+2) is 2026-12-16T22:00Z.
        val todayStart = Instant.parse("2026-12-16T22:00:00Z").epochSecond
        val tomorrowStart = todayStart + 24 * 3600
        val prices = p(
            todayStart - 900 to 1.0, // yesterday
            todayStart to 10.0,
            todayStart + 900 to 20.0,
            tomorrowStart to 30.0,
        )
        val now = Instant.ofEpochSecond(todayStart + 1000)
        val (today, tomorrow) = priceDays(prices, now)
        assertEquals(todayStart, today.midnight)
        assertEquals(listOf(10.0, 20.0), today.periods.map { it.eurMwh })
        assertEquals(listOf(30.0), tomorrow.periods.map { it.eurMwh })
        // Quarter-hour steps: each period ends 15 minutes after it starts.
        assertEquals(todayStart + 900, today.periods[0].end)
        assertEquals(20.0, today.periodAt(now)!!.eurMwh, 1e-9)
        assertEquals(15.0, today.average!!, 1e-9)
        assertEquals(10.0, today.low!!, 1e-9)
        assertEquals(20.0, today.high!!, 1e-9)
    }

    @Test
    fun emptyPricesGiveEmptyDays() {
        val (today, tomorrow) = priceDays(Points.EMPTY, Instant.parse("2026-12-17T12:00:00Z"))
        assertTrue(today.periods.isEmpty())
        assertTrue(tomorrow.periods.isEmpty())
        assertNull(today.average)
    }
}
