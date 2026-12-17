package fi.voimakiikari.app

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistorySeries
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.FlowDirection
import fi.voimakiikari.app.domain.borderStates
import fi.voimakiikari.app.domain.chartSeries
import fi.voimakiikari.app.domain.isStale
import fi.voimakiikari.app.domain.netPosition
import fi.voimakiikari.app.domain.quietBorders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TransfersTest {

    private val now = Instant.parse("2026-12-05T10:50:00Z")

    // Shape from server/README.md and the server's SnapshotBuilder.
    private val snapshotJson = """
        {
          "time": "2026-12-05T10:45:00Z",
          "generatedAt": "2026-12-05T10:46:10Z",
          "gridState": "normal",
          "consumptionMw": 11084.0, "productionMw": 10311.0, "netImportMw": -768.0,
          "frequencyHz": 50.01,
          "timestamps": {"gridState": "2026-12-05T10:42:00Z", "consumptionMw": "2026-12-05T10:45:00Z"},
          "production": {"nuclear": {"mw": 2591.0, "t": "2026-12-05T10:42:00Z"},
                         "solar": {"mw": 35.0, "t": "2026-12-05T10:45:00Z", "estimate": true}},
          "borders": {
            "SE1": {"link": "AC", "mw": -812.0, "t": "2026-12-05T10:45:00Z", "exportCapMw": 1500.0, "importCapMw": 1200.0, "capT": "2026-12-05T10:45:00Z"},
            "SE3": {"link": "DC", "mw": -1000.0, "t": "2026-12-05T10:45:00Z", "exportCapMw": null, "importCapMw": null, "capT": null},
            "EE": {"link": "DC", "mw": 1044.0, "t": "2026-12-05T10:15:00Z", "exportCapMw": 1016.0, "importCapMw": 1016.0, "capT": "2026-12-05T10:45:00Z"},
            "NO": {"link": "AC", "mw": 0.0, "t": "2026-12-05T10:45:00Z"},
            "AX_SE": {"link": "AC", "mw": 50.0, "t": "2026-12-05T10:45:00Z"},
            "RU": {"link": "none", "mw": null, "t": null}
          },
          "prices": {"dayAheadEurMwh": null, "dayAheadT": null, "imbalance420": {"eurMwh": null, "t": null}},
          "source": "Fingrid (CC BY 4.0), ENTSO-E"
        }
    """.trimIndent()

    private val snapshot = AppJson.decodeFromString<Snapshot>(snapshotJson)

    @Test
    fun parsesServerSnapshot() {
        assertEquals(11084.0, snapshot.consumptionMw!!, 0.0)
        assertEquals(-812.0, snapshot.borders.getValue("SE1").mw!!, 0.0)
        assertTrue(snapshot.production.getValue("solar").estimate)
        assertNull(snapshot.borders.getValue("RU").mw)
    }

    @Test
    fun flowsOlderThanThreePollIntervalsAreStale() {
        // Flow series: 3 min period, polled every 3 min, so stale after 9 min past the period end.
        assertFalse(isStale(87, Instant.parse("2026-12-05T10:38:00Z"), now)) // ends 10:41, 9 min ago
        assertTrue(isStale(87, Instant.parse("2026-12-05T10:37:00Z"), now)) // ends 10:40, 10 min ago
        assertFalse(isStale(87, null, now))
    }

    @Test
    fun borderStatesFollowRegistryOrderAndSign() {
        val states = borderStates(snapshot, now)
        assertEquals(listOf("SE1", "SE3", "EE", "NO", "AX_SE", "RU"), states.map { it.border.code })
        val byCode = states.associateBy { it.border.code }
        assertEquals(FlowDirection.IMPORT, byCode.getValue("SE1").direction)
        assertEquals(FlowDirection.EXPORT, byCode.getValue("EE").direction)
        assertEquals(FlowDirection.NONE, byCode.getValue("NO").direction)
        assertTrue(byCode.getValue("EE").stale)
        assertFalse(byCode.getValue("SE1").stale)
        assertEquals(1500.0, byCode.getValue("SE1").exportCapMw!!, 0.0)
    }

    @Test
    fun barsUseLinkSizeNotIntradayCapacity() {
        val byCode = borderStates(snapshot, now).associateBy { it.border.code }
        // SE1: 812 MW import on the 2,000 MW link, even though intraday import is 1,200 MW.
        assertEquals(812.0 / 2000.0, byCode.getValue("SE1").linkUse!!, 0.001)
        // EE: 1,044 MW is above the 1,016 MW market figure; the bar stops at full.
        assertEquals(1.0, byCode.getValue("EE").linkUse!!, 0.0)
        assertEquals(1000.0 / 1200.0, byCode.getValue("SE3").linkUse!!, 0.001)
        assertNull(byCode.getValue("NO").linkUse)
    }

    @Test
    fun netPositionSumsMainlandBordersOnly() {
        val net = netPosition(borderStates(snapshot, now), snapshot.consumptionMw)!!
        // -812 - 1000 + 1044 + 0; Åland (50) is not a Finnish border flow.
        assertEquals(-768.0, net.mw, 0.001)
        assertEquals(FlowDirection.IMPORT, net.direction)
        assertEquals(768.0 / 11084.0 * 100, net.shareOfConsumptionPct!!, 0.001)
        assertTrue(net.stale) // EE is stale
    }

    @Test
    fun quietBordersNeedAFullDayOfZeros() {
        val states = borderStates(snapshot, now)
        val history = History(
            series = mapOf(
                "flow.NO" to HistorySeries(t = listOf(1L, 2L), v = listOf(0.0, 0.0)),
                "flow.RU" to HistorySeries(t = listOf(1L, 2L), v = listOf(0.0, null)),
                "flow.SE1" to HistorySeries(t = listOf(1L, 2L), v = listOf(0.0, -800.0)),
            ),
        )
        assertEquals(setOf("NO", "RU"), quietBorders(states, history))
        assertTrue(quietBorders(states, null).isEmpty())
    }

    @Test
    fun chartSeriesTrimsMismatchedColumns() {
        val history = History(series = mapOf("flow.EE" to HistorySeries(t = listOf(1L, 2L, 3L), v = listOf(1.0, 2.0))))
        val series = chartSeries(history).single()
        assertEquals("EE", series.code)
        assertEquals(2, series.times.size)
    }
}

class MapBaseTest {
    @org.junit.Test
    fun bundledMapParsesAndCoversFinland() {
        val lines = java.io.File("src/main/assets/map_base.txt").readLines()
        val shapes = fi.voimakiikari.app.ui.transfers.MapBase.parse(lines)
        val finland = shapes.filter { it.kind == "FI" }
        org.junit.Assert.assertTrue(finland.isNotEmpty())
        // Helsinki's longitude and Utsjoki's latitude fall inside Finland's outline extent.
        org.junit.Assert.assertTrue(finland.any { s -> s.lon.min() < 25.0f && s.lon.max() > 25.0f })
        org.junit.Assert.assertTrue(finland.maxOf { it.lat.max() } > 69.5f)
        // Every link is drawn inside the map.
        for ((_, geo) in fi.voimakiikari.app.ui.transfers.LinkGeography) {
            for (p in listOf(geo.from, geo.to, geo.label)) {
                org.junit.Assert.assertTrue(p.first in 15.5..32.5 && p.second in 58.5..70.3)
            }
        }
    }
}
