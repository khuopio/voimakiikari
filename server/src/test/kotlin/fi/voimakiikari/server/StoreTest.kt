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
    fun maintenanceKeeps48HoursFullAnd15MinuteAveragesBeyond() {
        val store = tempStore()
        val old = now.minus(Duration.ofHours(50))
        // Five 3-minute samples in one 15-minute bucket, 50 h ago, averaging 3.0.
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
    fun forecastAtFindsTheCoveringPeriodOnly() {
        val store = tempStore()
        store.upsertForecasts(44, listOf(Point(now, 1200.0)), now)
        assertEquals(1200.0, store.forecastAt(44, now.plusSeconds(14 * 60), 15)?.value)
        assertNull(store.forecastAt(44, now.plusSeconds(15 * 60), 15))
    }
}
