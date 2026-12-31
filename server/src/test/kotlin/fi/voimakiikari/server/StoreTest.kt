package fi.voimakiikari.server

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoreTest {
    private val now = Instant.parse("2026-12-05T10:00:00Z")

    @Test
    fun upsertReplacesRevisedValues() {
        val store = tempStore()
        store.upsertSamples(87, listOf(Point(now, 1.0)))
        store.upsertSamples(87, listOf(Point(now, 2.0)))
        assertEquals(listOf(Point(now, 2.0)), store.samples(87, now, now))
    }

    @Test
    fun maintenanceKeeps7DaysFullAnd15MinuteAveragesBeyond() {
        val store = tempStore()
        val old = now.minus(Duration.ofDays(8))
        // Five 3-minute samples in one 15-minute bucket, 8 days ago, averaging 3.0.
        store.upsertSamples(193, (0 until 5).map { Point(old.plusSeconds(180L * it), it + 1.0) })
        store.upsertSamples(193, listOf(Point(now, 10.0)))
        store.upsertForecasts(245, listOf(Point(old, 1.0), Point(now.plus(Duration.ofHours(5)), 2.0)), now)

        store.maintain(now)

        assertEquals(listOf(Point(now, 10.0)), store.samples(193, old, now))
        val coarse = store.samples15m(193, old.minusSeconds(1), now)
        assertEquals(Point(old, 3.0), coarse.first())
        assertEquals(Point(now, 10.0), coarse.last())
        assertEquals(1, store.forecasts(245, old, now.plus(Duration.ofDays(1))).size, "past forecasts pruned, future kept")

        store.maintain(now.plus(Duration.ofDays(31)))
        assertEquals(emptyList(), store.samples15m(193, old.minusSeconds(1), now))
    }

    @Test
    fun fullHistoryKeepsEveryReadingAndFillsOlderTimeWithAverages() {
        val store = tempStore()
        val old = now.minus(Duration.ofDays(8))
        store.upsertSamples(177, (0 until 30).map { Point(old.plusSeconds(60L * it), 50.0) })
        store.maintain(now)
        // A one-minute dip six days ago, which a 15-minute average would hide.
        val recent = now.minus(Duration.ofDays(6))
        val readings = (0 until 30).map { Point(recent.plusSeconds(60L * it), if (it == 7) 49.85 else 50.0) }
        store.upsertSamples(177, readings)
        store.maintain(now)

        val full = store.samplesFull(177, old, now)
        assertEquals(readings, full.takeLast(30), "every reading of the last 7 days, unaveraged")
        assertEquals(listOf(Point(old, 50.0), Point(old.plusSeconds(900), 50.0)), full.dropLast(30))
    }

    @Test
    fun aHalfPrunedQuarterKeepsItsAverage() {
        val store = tempStore()
        val quarter = now.minus(Duration.ofDays(8))
        store.upsertSamples(177, (0 until 15).map { Point(quarter.plusSeconds(60L * it), it.toDouble()) })
        // The 7-day limit passes through the middle of the quarter, twice.
        val mid = quarter.plus(Store.FULL_RETENTION)
        store.maintain(mid.plusSeconds(400))
        store.maintain(mid.plusSeconds(700))
        store.maintain(mid.plusSeconds(1000))
        assertEquals(listOf(Point(quarter, 7.0)), store.samples15m(177, quarter, quarter.plusSeconds(899)))
        assertEquals(emptyList(), store.samples(177, quarter, quarter.plusSeconds(899)))
    }

    @Test
    fun forecastAtFindsTheCoveringPeriodOnly() {
        val store = tempStore()
        store.upsertForecasts(44, listOf(Point(now, 1200.0)), now)
        assertEquals(1200.0, store.forecastAt(44, now.plusSeconds(14 * 60), 15)?.value)
        assertNull(store.forecastAt(44, now.plusSeconds(15 * 60), 15))
    }
}
