package fi.voimakiikari.app

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistorySeries
import fi.voimakiikari.app.data.ProductionValue
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.data.BorderValue
import fi.voimakiikari.app.domain.forecastRange
import fi.voimakiikari.app.domain.netImportSeries
import fi.voimakiikari.app.domain.points
import fi.voimakiikari.app.domain.productionSummary
import fi.voimakiikari.app.domain.stack
import fi.voimakiikari.app.domain.statusSummary
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class StatusProductionTest {

    private val now = Instant.parse("2026-12-06T10:00:00Z") // 12:00 in Helsinki
    private val t = now.epochSecond

    private fun series(vararg pairs: Pair<Long, Double?>) =
        HistorySeries(t = pairs.map { it.first }, v = pairs.map { it.second })

    @Test
    fun pointsDropNullsAndGiveLastChange() {
        val p = series(1L to 10.0, 2L to null, 3L to 14.0).points()
        assertEquals(2, p.size)
        assertEquals(4.0, p.lastChange!!, 0.0)
        assertEquals(10.0, p.valueAt(2, maxAgeSeconds = 5)!!, 0.0)
        assertNull(p.valueAt(2, maxAgeSeconds = 0))
    }

    @Test
    fun forecastRangeCoversOnlyTheComingHours() {
        val h = History(series = mapOf("fc.wind" to series(t - 3600 to 9000.0, t to 1000.0, t + 3600 to 3000.0, t + 30 * 3600 to 9999.0)))
        val r = forecastRange(h, "fc.wind", now, 24)!!
        assertEquals(1000.0, r.minMw, 0.0)
        assertEquals(3000.0, r.maxMw, 0.0)
        assertNull(forecastRange(h, "fc.wind", now.plusSeconds(31 * 3600), 24))
        val p = h.points("fc.wind").until(t)
        assertEquals(2, p.size)
    }

    @Test
    fun nearestIndexPicksTheClosestPointInTime() {
        val p = series(0L to 1.0, 180L to 2.0, 360L to 3.0).points()
        assertEquals(0, p.nearestIndex(80))
        assertEquals(1, p.nearestIndex(100))
        assertEquals(2, p.nearestIndex(10_000))
        assertEquals(0, p.nearestIndex(-50))
        assertEquals(-1, p.nearestIndex(10_000, maxDistanceSeconds = 600))
        assertEquals(-1, series().points().nearestIndex(0))
    }

    @Test
    fun changeOverThreeMinutesForOneMinuteSeries() {
        val p = series(0L to 100.0, 60L to 110.0, 120L to 130.0, 180L to 160.0).points()
        assertEquals(60.0, p.changeOver(180)!!, 0.0)
        assertEquals(30.0, p.lastChange!!, 0.0)
    }

    @Test
    fun windShareOfCapacity() {
        val snapshot = Snapshot(windCapacityMw = 10000.0, production = mapOf("wind" to ProductionValue(2500.0, null)))
        assertEquals(25.0, productionSummary(snapshot, null, now).windOfCapacityPct!!, 0.001)
    }

    @Test
    fun netImportIsMinusTheSumOfMainlandFlows() {
        val history = History(
            series = mapOf(
                "flow.SE1" to series(100L to -800.0, 280L to -900.0),
                "flow.EE" to series(100L to 300.0, 280L to 200.0),
                // Åland is not a mainland border and is ignored.
                "flow.AX_SE" to series(100L to 50.0, 280L to 60.0),
            ),
        )
        val net = netImportSeries(history)
        assertArrayEquals(longArrayOf(100, 280), net.t)
        assertEquals(500.0, net.v[0], 0.0)
        assertEquals(700.0, net.v[1], 0.0)
        assertEquals(200.0, net.lastChange!!, 0.0)
    }

    @Test
    fun statusSummaryUsesSnapshotValuesAndHistoryChanges() {
        val fresh = "2026-12-06T09:54:00Z"
        val snapshot = Snapshot(
            gridState = "normal",
            consumptionMw = 11000.0,
            productionMw = 9000.0,
            timestamps = mapOf("consumptionMw" to fresh, "productionMw" to "2026-12-06T08:00:00Z", "gridState" to fresh),
            borders = mapOf("SE1" to BorderValue(mw = -1500.0, t = fresh), "EE" to BorderValue(mw = -500.0, t = fresh)),
        )
        val history = History(series = mapOf("sys.consumption" to series(t - 360 to 10950.0, t - 180 to 11000.0)))
        val s = statusSummary(snapshot, history, now)
        assertEquals("normal", s.gridState)
        assertEquals(50.0, s.consumption.changeMw!!, 0.0)
        assertEquals(false, s.consumption.stale)
        assertEquals(true, s.production.stale)
        assertEquals(2000.0, s.netImport.mw!!, 0.0)
    }

    @Test
    fun productionSharesFossilFreeAndDayRange() {
        val snapshot = Snapshot(
            production = mapOf(
                "nuclear" to ProductionValue(3000.0, "2026-12-06T09:54:00Z"),
                "wind" to ProductionValue(1000.0, "2026-12-06T09:54:00Z"),
                "districtHeating" to ProductionValue(1000.0, "2026-12-06T09:54:00Z"),
            ),
        )
        val midnightHelsinki = Instant.parse("2026-12-05T22:00:00Z").epochSecond
        val history = History(
            series = mapOf(
                // The 23:00 Helsinki value is yesterday and must not count towards today's range.
                "prod.wind" to series(midnightHelsinki - 3600 to 50.0, midnightHelsinki to 400.0, t - 180 to 1000.0),
            ),
        )
        val summary = productionSummary(snapshot, history, now)
        assertEquals(5000.0, summary.totalMw!!, 0.0)
        assertEquals(80.0, summary.fossilFreePct!!, 0.001)
        assertEquals("nuclear", summary.rows.first().type.key)
        val wind = summary.rows.first { it.type.key == "wind" }
        assertEquals(20.0, wind.sharePct!!, 0.001)
        assertEquals(400.0, wind.dayMinMw!!, 0.0)
        assertEquals(1000.0, wind.dayMaxMw!!, 0.0)
        assertEquals(600.0, wind.changeMw!!, 0.0)
    }

    @Test
    fun stackCarriesSlowerSeriesForward() {
        val history = History(
            series = mapOf(
                "prod.nuclear" to series(0L to 100.0, 180L to 110.0, 360L to 120.0),
                "fc.solar" to series(0L to 10.0),
            ),
        )
        val s = stack(history, listOf("prod.nuclear", "fc.solar"), 0)
        assertArrayEquals(longArrayOf(0, 180, 360), s.times)
        assertArrayEquals(doubleArrayOf(110.0, 120.0, 130.0), s.tops[1], 0.0)
        assertEquals(130.0, s.max, 0.0)
    }
}
