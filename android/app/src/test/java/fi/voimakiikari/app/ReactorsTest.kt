package fi.voimakiikari.app

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistorySeries
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.reactorRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ReactorsTest {
    private val now = Instant.parse("2026-12-17T10:30:00Z")

    @Test
    fun rowsInPlantOrderWithStalenessPerSource() {
        val snapshot = AppJson.decodeFromString(
            Snapshot.serializer(),
            """{"nuclearUnits": {
                "OL1": {"mw": 893.8, "t": "2026-12-17T10:25:00Z"},
                "OL2": {"mw": 742.9, "t": "2026-12-17T09:00:00Z"},
                "OL3": {"mw": 1565.7, "t": "2026-12-17T10:25:00Z"},
                "LO1": {"mw": 507.0, "t": "2026-12-17T08:00:00Z"},
                "LO2": {"mw": null, "t": null}}}""",
        )
        val t = now.epochSecond
        val history = History(series = mapOf("nuclear.OL3" to HistorySeries(t = listOf(t - 600, t - 300), v = listOf(1560.0, 1565.7))))
        val rows = reactorRows(snapshot, history, now)
        assertEquals(listOf("OL1", "OL2", "OL3", "LO1", "LO2"), rows.map { it.reactor.code })
        assertFalse(rows[0].stale)
        assertTrue("90 minutes old, TVO updates every 5", rows[1].stale)
        assertFalse("Loviisa: hourly and an hour late is normal", rows[3].stale)
        assertNull(rows[4].mw)
        assertEquals(2, rows[2].sparkline.size)
    }

    @Test
    fun emptyWhenTheServerSendsNoReactors() {
        assertTrue(reactorRows(Snapshot(), null, now).isEmpty())
    }
}
