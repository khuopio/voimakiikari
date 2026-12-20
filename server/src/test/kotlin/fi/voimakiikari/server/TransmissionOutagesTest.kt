package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransmissionOutagesTest {
    private val xml = resource("entsoe-a78-transmission.xml")

    @Test
    fun parsesBothDirections() {
        val items = TransmissionParser.parse(xml)
        assertEquals(2, items.size)
        val export = items.first()
        assertEquals("SE1", FinnishBorders.border(export.fromArea, export.toArea))
        assertEquals("export", FinnishBorders.direction(export.fromArea))
        assertEquals("import", FinnishBorders.direction(items[1].fromArea))
        assertEquals(listOf("Keminmaa - Svartbyn 400 kV"), export.assets)
        assertEquals(1100.0, export.availableAt(Instant.parse("2026-12-19T12:00:00Z")))
        assertEquals("Foreseen maintenance", export.reasonText)
        assertTrue(export.planned)
    }

    @Test
    fun asksEveryBorderBothWays() = runTest {
        val urls = mutableListOf<String>()
        val engine = MockEngine { req ->
            urls += req.url.toString()
            if ("In_Domain=10Y1001A1001A44P" in req.url.toString()) respond(xml, HttpStatusCode.OK) else respond(resource("entsoe-ack.xml"), HttpStatusCode.OK)
        }
        val client = EntsoeTransmissionClient(HttpClient(engine), "https://web-api.tp.entsoe.eu/api", "tok")
        val items = client.fetch(Instant.parse("2026-12-18T00:00:00Z"), Instant.parse("2027-01-18T00:00:00Z"))
        assertEquals(8, urls.size)
        assertTrue(urls.all { "documentType=A78" in it })
        assertEquals(2, items.size)
        assertTrue(client.lastNote!!.startsWith("A78: 1 documents"), client.lastNote)
    }

    @Test
    fun servedInOutagesAndSnapshot() = runTest {
        val now = Instant.parse("2026-12-19T12:00:00Z")
        val poller = OutagePoller(
            { _, _ -> emptyList() }, Clock.fixed(now, ZoneOffset.UTC),
            // The same message comes back from both direction queries; it is kept once per direction.
            fetchTransmission = { _, _ -> TransmissionParser.parse(xml) + TransmissionParser.parse(xml) },
        )
        poller.pollOnce()
        val list = OutageJson.list(poller, now, 7)["transmission"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("export", "import"), list.map { it["direction"]!!.jsonPrimitive.content })
        assertEquals("SE1", list.first()["border"]!!.jsonPrimitive.contentOrNull)
        assertEquals("ac", list.first()["assetType"]!!.jsonPrimitive.contentOrNull)
        assertEquals(1100.0, list.first()["availableMw"]!!.jsonPrimitive.double)
        assertEquals(2, OutageJson.summary(poller, now)["transmission"]!!.jsonArray.size)
    }
}
