package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutagesTest {
    private val xml = resource("entsoe-a80-outage.xml")

    private fun zip(vararg docs: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            docs.forEachIndexed { i, d ->
                z.putNextEntry(ZipEntry("doc$i.xml"))
                z.write(d.toByteArray())
                z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun parsesUnitCapacityAndSteps() {
        val o = OutageParser.parse(xml).single()
        assertEquals("Olkiluoto 3", o.unit)
        assertEquals("Olkiluoto", o.plant)
        assertEquals("B14", o.psrType)
        assertEquals(1600.0, o.installedMw)
        assertEquals(false, o.planned)
        assertEquals(Instant.parse("2026-12-19T06:00:00Z"), o.start)
        assertEquals(Instant.parse("2026-12-21T12:00:00Z"), o.end)
        assertEquals(1600.0, o.unavailableAt(Instant.parse("2026-12-19T22:00:00Z")))
        // Position 2881 at one-minute steps is 48 h after the start.
        assertEquals(800.0, o.unavailableAt(Instant.parse("2026-12-21T06:00:00Z")))
        assertNull(o.unavailableAt(Instant.parse("2026-12-21T12:00:00Z")))
        assertEquals(1600.0, o.maxUnavailableMw())
        assertEquals("Turbine trip, cause under investigation", o.reasonText)
    }

    @Test
    fun productionUnitWithoutDocStatusUsesPlantName() {
        // A77 as ENTSO-E sends it for Finland: no generation unit name and no docStatus.
        val a77 = xml.replace(Regex("<production_RegisteredResource.pSRType.powerSystemResources.name>.*?</production_RegisteredResource.pSRType.powerSystemResources.name>"), "")
            .replace(Regex("<docStatus>.*?</docStatus>"), "")
            .replace("<production_RegisteredResource.name>Olkiluoto</production_RegisteredResource.name>", "<production_RegisteredResource.name>Kosolankankaan tuulivoimapuisto</production_RegisteredResource.name>")
            .replace("B14", "B19")
        val o = OutageParser.latest(OutageParser.parse(a77)).single()
        assertEquals("Kosolankankaan tuulivoimapuisto", o.unit)
        assertNull(o.plant)
        assertEquals("wind", fuelOf(o.psrType))
    }

    @Test
    fun keepsNewestRevisionAndDropsWithdrawn() {
        val older = xml.replace("<revisionNumber>2</revisionNumber>", "<revisionNumber>1</revisionNumber>").replace("<quantity>0</quantity>", "<quantity>400</quantity>")
        val withdrawn = xml.replace("TEST-OL3-0001", "TEST-OTHER").replace("<value>A05</value>", "<value>A13</value>")
        val all = listOf(older, xml, withdrawn).flatMap { OutageParser.parse(it) }
        val kept = OutageParser.latest(all)
        assertEquals(listOf("TEST-OL3-0001"), kept.map { it.id })
        assertEquals(2, kept.single().revision)
    }

    @Test
    fun readsZipAnswersAndAcknowledgements() = runTest {
        val urls = mutableListOf<String>()
        val engine = MockEngine { req ->
            urls += req.url.toString()
            if ("A80" in req.url.toString()) respond(zip(xml), HttpStatusCode.OK) else respond(resource("entsoe-ack.xml"), HttpStatusCode.OK)
        }
        val client = EntsoeOutageClient(HttpClient(engine), "https://web-api.tp.entsoe.eu/api", "tok")
        val outages = client.fetch(Instant.parse("2026-12-18T00:00:00Z"), Instant.parse("2027-01-18T00:00:00Z"))
        assertEquals(listOf("Olkiluoto 3"), outages.map { it.unit })
        assertEquals(2, urls.size)
        assertTrue(urls.all { "BiddingZone_Domain=10YFI-1--------U" in it && "periodStart=202612180000" in it }, urls.toString())
        assertTrue(client.lastNote!!.contains("A80: 1 documents"), client.lastNote)
        assertTrue(client.lastNote!!.contains("A77: "), client.lastNote)
    }

    @Test
    fun summaryAndListJson() = runTest {
        val now = Instant.parse("2026-12-19T22:00:00Z")
        val planned = xml.replace("TEST-OL3-0001", "TEST-HYDRO").replace("<businessType>A54</businessType>", "<businessType>A53</businessType>")
            .replace("2026-12-19", "2026-12-23").replace("2026-12-21", "2026-12-24")
        val poller = OutagePoller({ _, _ -> OutageParser.parse(xml) + OutageParser.parse(planned) }, Clock.fixed(now, ZoneOffset.UTC))
        poller.pollOnce()
        val summary = OutageJson.summary(poller, now)
        assertEquals(1600.0, summary["unplannedMw"]!!.jsonPrimitive.double)
        assertEquals(1, summary["count"]!!.jsonPrimitive.int)
        val list = Json.parseToJsonElement(OutageJson.list(poller, now, 7).toString()).jsonObject
        val items = list["outages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("TEST-OL3-0001", "TEST-HYDRO"), items.map { it["id"]!!.jsonPrimitive.content })
        assertEquals("nuclear", items.first()["fuel"]!!.jsonPrimitive.content)
        assertEquals(1, OutageJson.list(poller, now, 1)["outages"]!!.jsonArray.size)
    }
}
