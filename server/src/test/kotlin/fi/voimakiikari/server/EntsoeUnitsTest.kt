package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EntsoeUnitsTest {
    @Test
    fun parsesUnitsAndFillsA03Gaps() {
        val points = EntsoeUnitClient.parseA73(resource("entsoe-a73-nuclear.xml"))
        val lo1 = points.filter { it.unitName == "Loviisa 1" }
        assertEquals(listOf(507.0, 507.0, 505.0), lo1.map { it.mw })
        assertEquals(Instant.parse("2026-12-16T02:00:00Z"), lo1.last().start)
        assertEquals("44W-LOVIISA-1-TEST", lo1.first().unitEic)
        assertEquals(setOf("Loviisa 1", "LOVIISA 2", "Olkiluoto 3"), points.map { it.unitName }.toSet())
    }

    @Test
    fun acknowledgementIsNoDataAndKeepsItsReason() = runTest {
        val engine = MockEngine { respond(resource("entsoe-ack.xml"), HttpStatusCode.OK) }
        val client = EntsoeUnitClient(HttpClient(engine), "https://web-api.tp.entsoe.eu/api", "tok")
        assertTrue(client.nuclear(Instant.parse("2026-12-16T00:00:00Z"), Instant.parse("2026-12-17T00:00:00Z")).isEmpty())
        assertTrue(client.lastNote!!.startsWith("HTTP 200: "), client.lastNote)
    }

    @Test
    fun matchesLoviisaUnitsByName() {
        assertEquals("nuclear.LO1", EntsoeUnitSeries.forUnit("Loviisa 1")?.key)
        assertEquals("nuclear.LO2", EntsoeUnitSeries.forUnit("LOVIISA 2")?.key)
        assertEquals("nuclear.LO2", EntsoeUnitSeries.forUnit("Loviisa unit 2")?.key)
        assertEquals("nuclear.LO1", EntsoeUnitSeries.forUnit("LO1")?.key)
        assertEquals("nuclear.LO2", EntsoeUnitSeries.forUnit("LO_2")?.key)
        assertNull(EntsoeUnitSeries.forUnit("Olkiluoto 1"))
        assertNull(EntsoeUnitSeries.forUnit("OL1"))
        assertNull(EntsoeUnitSeries.forUnit("Loviisa 12"))
    }

    @Test
    fun requestsNuclearUnitsForFinland() = runTest {
        val urls = mutableListOf<String>()
        val engine = MockEngine { req ->
            urls += req.url.toString()
            respond(resource("entsoe-a73-nuclear.xml"), HttpStatusCode.OK)
        }
        val client = EntsoeUnitClient(HttpClient(engine), "https://web-api.tp.entsoe.eu/api", "tok")
        client.nuclear(Instant.parse("2026-12-16T00:00:00Z"), Instant.parse("2026-12-17T00:00:00Z"))
        val url = urls.single()
        for (part in listOf("documentType=A73", "processType=A16", "psrType=B14", "in_Domain=10YFI-1--------U", "periodStart=202612160000")) {
            assertTrue(part in url, url)
        }
    }

    @Test
    fun pollerStoresLoviisaOnlyAndAsksTwoDays() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-17T10:40:00Z"))
        val store = tempStore()
        val asked = mutableListOf<Pair<Instant, Instant>>()
        val all = EntsoeUnitClient.parseA73(resource("entsoe-a73-nuclear.xml"))
        val poller = EntsoeUnitPoller({ f, t -> asked += f to t; if (asked.size == 1) all else emptyList() }, store, clock)
        poller.pollOnce()
        assertEquals(
            listOf(
                Instant.parse("2026-12-16T00:00:00Z") to Instant.parse("2026-12-17T00:00:00Z"),
                Instant.parse("2026-12-17T00:00:00Z") to Instant.parse("2026-12-18T00:00:00Z"),
            ),
            asked,
        )
        assertEquals(Point(Instant.parse("2026-12-16T02:00:00Z"), 505.0), store.latestSample(900_011))
        assertEquals(0.0, store.latestSample(900_012)?.value)
        assertEquals(listOf("LOVIISA 2", "Loviisa 1", "Olkiluoto 3"), poller.unitsSeen)
        assertNull(poller.lastError)
    }

    @Test
    fun historyServesLoviisa() {
        val clock = MutableClock(Instant.parse("2026-12-17T10:30:00Z"))
        val store = tempStore()
        store.upsertSamples(900_012, listOf(Point(Instant.parse("2026-12-17T08:00:00Z"), 496.0)))
        val body = HistoryBuilder(store, clock).build(mapOf("series" to "nuclear.LO2", "range" to "6h")).toString()
        assertTrue("\"key\":\"nuclear.LO2\"" in body && "496.0" in body, body)
    }
}
