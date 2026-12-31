package fi.voimakiikari.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApplicationTest {
    private val now = Instant.parse("2026-12-05T10:46:10Z")
    private val clock = MutableClock(now)
    private val t = Instant.parse("2026-12-05T10:45:00Z")

    private fun seededStore(): Store = tempStore().apply {
        upsertSamples(900_003, listOf(Point(Instant.parse("2026-12-05T10:45:00Z"), 1565.7)))
        upsertSamples(193, listOf(Point(t, 11084.0)))
        upsertSamples(192, listOf(Point(t, 10311.0)))
        upsertSamples(194, listOf(Point(t, -768.0)))
        upsertSamples(209, listOf(Point(t, 1.0)))
        upsertSamples(188, listOf(Point(t, 2591.0)))
        upsertSamples(87, listOf(Point(t.minusSeconds(180), -700.0), Point(t, -812.0)))
        upsertForecasts(44, listOf(Point(Instant.parse("2026-12-05T10:45:00Z"), 1500.0)), now)
        upsertForecasts(38, listOf(Point(Instant.parse("2026-12-05T10:45:00Z"), 1200.0)), now)
        upsertForecasts(248, listOf(Point(Instant.parse("2026-12-05T10:45:00Z"), 35.0)), now)
        upsertPrices(listOf(PricePoint(Instant.parse("2026-12-05T10:45:00Z"), Instant.parse("2026-12-05T11:00:00Z"), 48.2)))
    }

    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun snapshotHasTheSpecShape() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val res = client.get("/snapshot")
        assertEquals(HttpStatusCode.OK, res.status)
        val s = obj(res.bodyAsText())
        assertEquals("2026-12-05T10:45:00Z", s["time"]!!.jsonPrimitive.content)
        assertEquals("normal", s["gridState"]!!.jsonPrimitive.content)
        assertEquals(11084.0, s["consumptionMw"]!!.jsonPrimitive.double)
        assertEquals(-768.0, s["netImportMw"]!!.jsonPrimitive.double)
        assertEquals("2026-12-05T10:45:00Z", s["timestamps"]!!.jsonObject["consumptionMw"]!!.jsonPrimitive.content)

        val nuclear = s["production"]!!.jsonObject["nuclear"]!!.jsonObject
        assertEquals(2591.0, nuclear["mw"]!!.jsonPrimitive.double)
        val solar = s["production"]!!.jsonObject["solar"]!!.jsonObject
        assertEquals(35.0, solar["mw"]!!.jsonPrimitive.double)
        assertEquals("true", solar["estimate"]!!.jsonPrimitive.content)

        val borders = s["borders"]!!.jsonObject
        assertEquals(listOf("SE1", "SE3", "EE", "NO", "AX_SE"), borders.keys.toList())
        val se1 = borders["SE1"]!!.jsonObject
        assertEquals("AC", se1["link"]!!.jsonPrimitive.content)
        assertEquals(-812.0, se1["mw"]!!.jsonPrimitive.double)
        assertEquals(1500.0, se1["exportCapMw"]!!.jsonPrimitive.double)
        assertEquals(1200.0, se1["importCapMw"]!!.jsonPrimitive.double)
        assertEquals(JsonNull, borders["SE3"]!!.jsonObject["mw"], "missing values are explicit nulls")
        assertFalse("exportCapMw" in borders["NO"]!!.jsonObject, "borders without capacity series have no capacity fields")
        assertEquals(48.2, s["prices"]!!.jsonObject["dayAheadEurMwh"]!!.jsonPrimitive.double)

        val units = s["nuclearUnits"]!!.jsonObject
        assertEquals(listOf("OL1", "OL2", "OL3", "LO1", "LO2"), units.keys.toList())
        assertEquals(1565.7, units["OL3"]!!.jsonObject["mw"]!!.jsonPrimitive.double)
        assertEquals(JsonNull, units["LO1"]!!.jsonObject["mw"])
    }

    @Test
    fun snapshotSumsScheduledAndDirectRegulationAsPositiveMw() = testApplication {
        val q = Instant.parse("2026-12-05T10:30:00Z")
        val store = seededStore().apply {
            upsertSamples(385, listOf(Point(q, 40.0)))
            upsertSamples(390, listOf(Point(q, 10.0)))
            upsertSamples(386, listOf(Point(q, -21.0)))
            // Direct activation from an older quarter hour is not added.
            upsertSamples(389, listOf(Point(q.minusSeconds(900), -5.0)))
        }
        application { module(ServerState(store, clock, null, null, "none")) }
        val s = obj(client.get("/snapshot").bodyAsText())
        assertEquals(50.0, s["regulationUpMw"]!!.jsonPrimitive.double)
        assertEquals(21.0, s["regulationDownMw"]!!.jsonPrimitive.double)
        assertEquals("2026-12-05T10:30:00Z", s["timestamps"]!!.jsonObject["regulationUpMw"]!!.jsonPrimitive.content)
    }

    @Test
    fun historyReturnsColumnarSeries() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val h = obj(client.get("/history?series=flow.SE1,44,price.dayAhead&range=6h").bodyAsText())
        assertEquals("full", h["resolution"]!!.jsonPrimitive.content)
        val series = h["series"]!!.jsonObject
        val se1 = series["flow.SE1"]!!.jsonObject
        assertEquals(listOf(t.minusSeconds(180).epochSecond, t.epochSecond), se1["t"]!!.jsonArray.map { it.jsonPrimitive.content.toLong() })
        assertEquals(listOf(-700.0, -812.0), se1["v"]!!.jsonArray.map { it.jsonPrimitive.double })
        assertEquals("forecast", (series["44"] as JsonObject)["kind"]!!.jsonPrimitive.content)
        assertEquals(1, series["price.dayAhead"]!!.jsonObject["v"]!!.jsonArray.size)
    }

    @Test
    fun fullResolutionOver7DaysTakesFewSeries() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val h = obj(client.get("/history?series=flow.SE1&range=7d&resolution=full").bodyAsText())
        assertEquals("full", h["resolution"]!!.jsonPrimitive.content)
        assertEquals(listOf(-700.0, -812.0), h["series"]!!.jsonObject["flow.SE1"]!!.jsonObject["v"]!!.jsonArray.map { it.jsonPrimitive.double })
        val eleven = List(11) { "flow.SE1" }.joinToString(",")
        assertEquals(HttpStatusCode.BadRequest, client.get("/history?series=$eleven&range=7d&resolution=full").status)
        assertEquals(HttpStatusCode.OK, client.get("/history?series=$eleven&range=24h&resolution=full").status)
    }

    @Test
    fun historyUses15MinutesBeyond48Hours() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val h = obj(client.get("/history?series=flow.SE1&range=7d").bodyAsText())
        assertEquals("15m", h["resolution"]!!.jsonPrimitive.content)
        // The two 3-minute samples at 10:42 and 10:45 fall in two different 15-minute buckets (10:30 and 10:45).
        assertEquals(2, h["series"]!!.jsonObject["flow.SE1"]!!.jsonObject["v"]!!.jsonArray.size)
    }

    @Test
    fun historyRejectsBadRequests() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        assertEquals(HttpStatusCode.BadRequest, client.get("/history").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/history?series=nope").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/history?series=87&range=1y").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/history?series=87&from=2026-01-01T00:00:00Z&to=2026-12-01T00:00:00Z").status)
    }

    @Test
    fun healthReportsWithoutLeakingKeys() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val body = client.get("/health").bodyAsText()
        assertTrue(body.contains("\"status\":\"ok\""))
        val h = obj(body)
        assertTrue(h["dbSizeBytes"]!!.jsonPrimitive.content.toLong() > 0)
        assertTrue("fingrid" in h)
    }

    @Test
    fun historyIsRateLimitedPerClient() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none", historyPerMinute = 3)) }
        repeat(3) { assertEquals(HttpStatusCode.OK, client.get("/history?series=87") { header("X-Forwarded-For", "192.0.2.1") }.status) }
        assertEquals(HttpStatusCode.TooManyRequests, client.get("/history?series=87") { header("X-Forwarded-For", "192.0.2.1") }.status)
        assertEquals(HttpStatusCode.OK, client.get("/history?series=87") { header("X-Forwarded-For", "192.0.2.2") }.status)
        assertEquals(HttpStatusCode.OK, client.get("/snapshot") { header("X-Forwarded-For", "192.0.2.1") }.status)
    }

    @Test
    fun configMasksKeysWhenPrinted() {
        val c = Config.fromEnv(mapOf("FINGRID_API_KEY" to "abc123", "ENTSOE_API_KEY" to "xyz"))
        assertEquals("abc123", c.fingridApiKey)
        assertFalse(c.toString().contains("abc123") || c.toString().contains("xyz"))
        assertEquals(Duration.ofMillis(2_100), c.fingridSpacing)
    }

    @Test
    fun snapshotCarriesTheFeedStatus() = testApplication {
        application { module(ServerState(seededStore(), clock, null, null, "none")) }
        val status = obj(client.get("/snapshot").bodyAsText())["serverStatus"]!!.jsonObject
        // No poller here (as with POLLING_ENABLED=false) and no ENTSO-E key.
        assertEquals("degraded", status["status"]!!.jsonPrimitive.content)
        assertEquals("off", status["fingrid"]!!.jsonObject["state"]!!.jsonPrimitive.content)
        assertEquals("not_configured", status["entsoe"]!!.jsonObject["state"]!!.jsonPrimitive.content)
    }
}
