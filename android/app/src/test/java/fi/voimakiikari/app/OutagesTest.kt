package fi.voimakiikari.app

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.Outage
import fi.voimakiikari.app.data.OutageList
import fi.voimakiikari.app.data.OutageSummary
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.OutageLevel
import fi.voimakiikari.app.domain.alertLevel
import fi.voimakiikari.app.domain.groupOutages
import fi.voimakiikari.app.domain.groupTransmission
import fi.voimakiikari.app.domain.borderOutages
import fi.voimakiikari.app.data.TransmissionOutage
import fi.voimakiikari.app.domain.isPartial
import fi.voimakiikari.app.domain.outageAlerts
import fi.voimakiikari.app.domain.outageName
import fi.voimakiikari.app.domain.reactorOf
import fi.voimakiikari.app.domain.reactorOutages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OutagesTest {
    @Test
    fun matchesReactorsByUnitName() {
        assertEquals("OL3", reactorOf(Outage(unit = "Olkiluoto 3"))?.code)
        assertEquals("LO2", reactorOf(Outage(unit = "LOVIISA_2"))?.code)
        assertEquals("OL1", reactorOf(Outage(unit = "OL1"))?.code)
        assertEquals("OL2", reactorOf(Outage(unit = "Olkiluoto 2 B2"))?.code)
        assertNull(reactorOf(Outage(unit = "Loviisa 12")))
        assertNull(reactorOf(Outage(unit = "Olkiluoto")))
    }

    @Test
    fun alertsOnBigUnplannedOutagesOnly() {
        val snap = Snapshot(
            outages = OutageSummary(
                active = listOf(
                    Outage("a", unit = "A", planned = false, unavailableMw = 300.0),
                    Outage("b", unit = "B", planned = false, unavailableMw = 299.0),
                    Outage("c", unit = "C", planned = true, unavailableMw = 1600.0),
                    Outage("d", unit = "Kosolankankaan tuulivoimapuisto", fuel = "wind", planned = false, unavailableMw = 390.0),
                ),
            ),
        )
        assertEquals(listOf("a", "d"), outageAlerts(snap).map { it.id })
        assertEquals(OutageLevel.RED, alertLevel(outageAlerts(snap)))
        assertEquals(OutageLevel.YELLOW, alertLevel(outageAlerts(snap).filter { it.id == "d" }))
        assertTrue(outageAlerts(Snapshot()).isEmpty())
    }

    @Test
    fun keepsBiggestOutagePerReactor() {
        val snap = Snapshot(outages = OutageSummary(active = listOf(Outage("x", unit = "OL2", unavailableMw = 100.0), Outage("y", unit = "Olkiluoto 2", unavailableMw = 890.0))))
        assertEquals("y", reactorOutages(snap)["OL2"]?.id)
    }

    @Test
    fun groupsActiveAndUpcoming() {
        val g = groupOutages(
            listOf(
                Outage("up", start = "2026-12-20T00:00:00Z", end = "2026-12-21T00:00:00Z"),
                Outage("small", start = "2026-12-19T00:00:00Z", end = "2026-12-20T00:00:00Z", unavailableMw = 50.0),
                Outage("big", start = "2026-12-19T00:00:00Z", end = "2026-12-20T00:00:00Z", unavailableMw = 500.0),
                Outage("over", start = "2026-12-18T00:00:00Z", end = "2026-12-19T11:00:00Z"),
            ),
            Instant.parse("2026-12-19T12:00:00Z"),
        )
        assertEquals(listOf("big", "small"), g.active.map { it.id })
        assertEquals(listOf("up"), g.upcoming.map { it.id })
    }

    @Test
    fun namesAndPartialOutages() {
        assertEquals("G1 (Imatra)", outageName(Outage(unit = "G1", plant = "Imatra")))
        assertEquals("Olkiluoto 3", outageName(Outage(unit = "Olkiluoto 3", plant = "Olkiluoto")))
        assertTrue(Outage(installedMw = 507.0, unavailableMw = 250.0).isPartial())
    }

    @Test
    fun parsesServerJson() {
        val json = """{"generatedAt":"2026-12-19T22:00:00Z","days":7,"alertMw":300.0,"outages":[{"id":"TEST","unit":"Olkiluoto 3","plant":"Olkiluoto","fuel":"nuclear","installedMw":1600.0,"unavailableMw":1600.0,"maxUnavailableMw":1600.0,"planned":false,"active":true,"start":"2026-12-19T06:00:00Z","end":"2026-12-21T12:00:00Z","reason":null,"revision":2}]}"""
        val list = AppJson.decodeFromString<OutageList>(json)
        assertEquals("Olkiluoto 3", list.outages.single().unit)
        assertEquals(false, list.outages.single().planned)
    }

    @Test
    fun groupsBorderOutagesAndParsesThem() {
        val json = """{"outages":[],"transmission":[{"id":"T","border":"SE1","direction":"export","assets":["Line"],"assetType":"ac","availableMw":1100.0,"minAvailableMw":1100.0,"planned":true,"active":true,"start":"2026-12-19T06:00:00Z","end":"2026-12-20T16:00:00Z","reason":null,"revision":3}]}"""
        val list = AppJson.decodeFromString<OutageList>(json)
        val g = groupTransmission(
            list.transmission!! + TransmissionOutage("later", border = "EE", start = "2026-12-21T00:00:00Z", end = "2026-12-22T00:00:00Z"),
            Instant.parse("2026-12-19T12:00:00Z"),
        )
        assertEquals(listOf("T"), g.active.map { it.id })
        assertEquals(listOf("later"), g.upcoming.map { it.id })
        val snap = Snapshot(outages = OutageSummary(transmission = list.transmission!!))
        assertEquals(1100.0, borderOutages(snap)["SE1"]?.single()?.availableMw)
        assertNull(AppJson.decodeFromString<OutageList>("""{"outages":[]}""").transmission)
    }
}
