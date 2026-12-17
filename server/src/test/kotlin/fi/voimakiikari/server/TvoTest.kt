package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvoTest {
    // Shaped after what tvo.fi returned on 17.12.2026: three stamp blocks, then ol3, ol2, ol1.
    private val sample = """
        <?xml version="1.0" encoding="UTF-8"?>
        <response>
          <item><TimeCreated>1797503137963</TimeCreated><TimeModified>1797503137963</TimeModified><Modifier/></item>
          <item><TimeCreated>1797503137963</TimeCreated><TimeModified>1797503137963</TimeModified><Modifier/></item>
          <item><TimeCreated>1797503137965</TimeCreated><TimeModified>1797503137965</TimeModified><Modifier/>
            <ol3>1565.7</ol3><ol2>742.9</ol2><ol1>893.8</ol1></item>
        </response>
    """.trimIndent()

    @Test
    fun parsesUnitsFromXml() {
        assertEquals(mapOf("ol3" to 1565.7, "ol2" to 742.9, "ol1" to 893.8), TvoClient.parse(sample))
    }

    @Test
    fun parsesAttributesCommasAndJson() {
        assertEquals(mapOf("ol1" to 0.0, "ol3" to 1600.5), TvoClient.parse("""<x><OL1 unit="MW"> 0 </OL1><ol3>1600,5</ol3></x>"""))
        assertEquals(mapOf("ol2" to 880.0), TvoClient.parse("""{"ol2": "880", "TimeCreated": 1}"""))
    }

    @Test
    fun unknownFormatIsAnError() {
        assertFailsWith<IllegalStateException> { TvoClient.parse("<html>maintenance</html>") }
    }

    @Test
    fun postsLikeTheSiteAndIdentifiesItself() = runTest {
        var method: HttpMethod? = null
        var agent: String? = null
        val engine = MockEngine { req ->
            method = req.method
            agent = req.headers["User-Agent"]
            respond(sample, HttpStatusCode.OK)
        }
        val values = TvoClient(HttpClient(engine)).fetch()
        assertEquals(3, values.size)
        assertEquals(HttpMethod.Post, method)
        assertTrue(agent!!.startsWith("Voimakiikari"))
    }

    @Test
    fun pollerStoresOneSamplePerUnitAtTheMinute() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-17T10:25:37Z"))
        val store = tempStore()
        val poller = TvoPoller({ TvoClient.parse(sample) }, store, clock)
        poller.pollOnce()
        val ol3 = store.latestSample(TvoSeries.dataset("nuclear.OL3")!!.id)
        assertEquals(Point(Instant.parse("2026-12-17T10:25:00Z"), 1565.7), ol3)
        assertNotNull(poller.lastSuccess)
        assertNull(poller.lastError)

        val failing = TvoPoller({ error("HTTP 503") }, store, clock)
        failing.pollOnce()
        assertEquals("HTTP 503", failing.lastError)
    }

    @Test
    fun historyServesTvoSeries() {
        val clock = MutableClock(Instant.parse("2026-12-17T10:30:00Z"))
        val store = tempStore()
        store.upsertSamples(900_001, listOf(Point(Instant.parse("2026-12-17T10:25:00Z"), 893.8)))
        val body = HistoryBuilder(store, clock).build(mapOf("series" to "nuclear.OL1", "range" to "6h")).toString()
        assertTrue("\"key\":\"nuclear.OL1\"" in body, body)
        assertTrue("893.8" in body, body)
    }
}
