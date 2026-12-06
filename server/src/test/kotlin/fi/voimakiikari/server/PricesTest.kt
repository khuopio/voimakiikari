package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PricesTest {
    @Test
    fun parsesA03CurveAndFillsOmittedPositions() {
        val prices = EntsoePriceSource.parseA44(resource("entsoe-a44-a03.xml"))
        assertEquals(4, prices.size)
        assertEquals(listOf(12.50, 12.50, -1.02, -1.02), prices.map { it.eurMwh })
        assertEquals(Instant.parse("2026-12-04T23:00:00Z"), prices.first().start)
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), prices.last().end)
    }

    @Test
    fun acknowledgementMeansNoData() {
        assertTrue(EntsoePriceSource.parseA44(resource("entsoe-ack.xml")).isEmpty())
    }

    @Test
    fun requestsFinnishDayAheadPricesWithToken() = runTest {
        var url = ""
        val engine = MockEngine { req ->
            url = req.url.toString()
            respond(resource("entsoe-a44-a03.xml"), HttpStatusCode.OK)
        }
        val source = EntsoePriceSource(HttpClient(engine), "https://web-api.tp.entsoe.eu/api", "tok")
        val prices = source.dayAhead(Instant.parse("2026-12-04T22:00:00Z"), Instant.parse("2026-12-05T22:00:00Z"))
        assertEquals(4, prices.size)
        assertTrue("documentType=A44" in url)
        assertTrue("in_Domain=10YFI-1--------U" in url)
        assertTrue("periodStart=202612042200" in url)
    }

    @Test
    fun pollerStoresPricesForYesterdayTodayAndTomorrow() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-05T08:00:00Z"))
        val store = tempStore()
        var asked: Pair<Instant, Instant>? = null
        val source = object : PriceSource {
            override val name = "fake"
            override suspend fun dayAhead(from: Instant, to: Instant): List<PricePoint> {
                asked = from to to
                return listOf(PricePoint(Instant.parse("2026-12-05T08:00:00Z"), Instant.parse("2026-12-05T08:15:00Z"), 42.0))
            }
        }
        PricePoller(source, store, clock).pollOnce()
        // Helsinki is UTC+2 in December.
        assertEquals(Instant.parse("2026-12-03T22:00:00Z") to Instant.parse("2026-12-06T22:00:00Z"), asked)
        assertEquals(42.0, store.priceAt(PriceType.DAY_AHEAD, clock.now)?.eurMwh)
    }

    @Test
    fun pollerReportsFailingAfterThreeMissedIntervals() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-05T08:00:00Z"))
        var fail = false
        val source = object : PriceSource {
            override val name = "fake"
            override suspend fun dayAhead(from: Instant, to: Instant): List<PricePoint> =
                if (fail) error("ENTSO-E down") else emptyList()
        }
        val poller = PricePoller(source, tempStore(), clock)
        poller.pollOnce()
        assertEquals(clock.now, poller.lastSuccess)
        fail = true
        clock.advance(java.time.Duration.ofMinutes(80))
        poller.pollOnce()
        assertEquals("ENTSO-E down", poller.lastError)
        assertEquals(false, poller.failing())
        clock.advance(java.time.Duration.ofMinutes(20))
        assertEquals(true, poller.failing())
        assertEquals(false, PricePoller(NoPriceSource, tempStore(), clock).failing(), "no source is not configured, not failing")
    }
}
