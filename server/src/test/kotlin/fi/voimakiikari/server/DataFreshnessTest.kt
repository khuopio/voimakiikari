package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DataFreshnessTest {
    private val start = Instant.parse("2026-12-16T16:00:00Z")
    private val clock = MutableClock(start)
    private val fake = FakeFingrid()
    private val store = tempStore()
    private val limiter = RateLimiter(Duration.ofMillis(2_100), 9_500, clock) { clock.advance(it) }
    private val client = FingridClient(fake.client, "https://data.fingrid.fi/api", "k", limiter)
    private val poller = Poller(Registry.datasets, client, store, clock) { clock.advance(it) }

    private suspend fun runUntil(until: Instant) {
        while (clock.now.isBefore(until)) {
            val next = poller.nextDataset()
            val due = poller.status().getValue(next.id).nextDue!!
            if (due.isAfter(clock.now)) clock.now = minOf(due, until) else poller.pollOnce(next)
        }
    }

    private fun ds(id: Int) = Registry.dataset(id)!!

    @Test
    fun defaultLimitsFollowTierAndPeriod() {
        assertEquals(Duration.ofMinutes(39), DataFreshness.rule(ds(87)).maxAge, "3-min series polled every 3 min")
        assertEquals(Duration.ofMinutes(75), DataFreshness.rule(ds(260)).maxAge, "15-min series polled every 15 min")
        assertTrue(DataFreshness.rule(ds(195)).exempt, "Russia flow publishes nothing")
    }

    @Test
    fun seriesThatStopsPublishingGoesStaleWhileFetchesStillWork() = runTest {
        // Kinetic energy stops at 16:45 UTC (18:45 Finnish time), as on 16.12.2026.
        fake.publishedUntil[260] = Instant.parse("2026-12-16T16:45:00Z")
        runUntil(start.plus(Duration.ofMinutes(60)))
        assertTrue(poller.staleData().isEmpty(), "within the limit nothing is stale")

        runUntil(Instant.parse("2026-12-16T18:30:00Z"))
        assertTrue(poller.staleDatasets().isEmpty(), "every fetch succeeded")
        assertEquals(listOf(260), poller.staleData())
        val f = poller.dataFreshness().getValue(260)
        assertEquals(Instant.parse("2026-12-16T16:45:00Z"), f.newest)
        assertEquals(90L, f.minutes, "newest quarter ended 17:00, now 18:30")
    }

    @Test
    fun forecastGoesStaleWhenItsHorizonRunsDown() = runTest {
        fake.publishedUntil[245] = start.plus(Duration.ofHours(30))
        runUntil(start.plus(Duration.ofMinutes(20)))
        assertTrue(245 in poller.staleData(), "wind forecast reaching only 30 h ahead")
        assertFalse(248 in poller.staleData())
    }

    @Test
    fun emptySeriesIsStaleOnlyAfterAFetchWorked() = runTest {
        fake.publishedUntil[260] = Instant.EPOCH
        assertFalse(260 in poller.staleData(), "not fetched yet")
        runUntil(start.plus(Duration.ofMinutes(5)))
        assertTrue(260 in poller.staleData())
        assertFalse(195 in poller.staleData(), "exempt")
    }

    @Test
    fun pricesMustCoverNowAndTomorrowInTheAfternoon() {
        val dayStart = Instant.parse("2026-12-16T22:00:00Z") // 17.12. 00:00 in Helsinki
        val today = (0 until 96).map {
            val s = dayStart.plus(Duration.ofMinutes(15L * it))
            PricePoint(s, s.plusSeconds(900), 50.0)
        }
        store.upsertPrices(today)
        // 12:00 Helsinki: today is enough.
        assertFalse(DataFreshness.checkPrices(store, Instant.parse("2026-12-17T10:00:00Z")).stale)
        // 17:00 Helsinki: tomorrow should be in.
        assertTrue(DataFreshness.checkPrices(store, Instant.parse("2026-12-17T15:00:00Z")).stale)
        store.upsertPrices(today.map { PricePoint(it.start.plus(Duration.ofDays(1)), it.end.plus(Duration.ofDays(1)), 40.0) })
        assertFalse(DataFreshness.checkPrices(store, Instant.parse("2026-12-17T15:00:00Z")).stale)
        assertTrue(DataFreshness.checkPrices(tempStore(), Instant.parse("2026-12-17T10:00:00Z")).stale, "no prices at all")
    }

    @Test
    fun healthDegradesAndNamesTheStaleSeries() = runTest {
        fake.publishedUntil[260] = Instant.parse("2026-12-16T16:45:00Z")
        runUntil(Instant.parse("2026-12-16T18:30:00Z"))
        testApplication {
            application { module(ServerState(store, clock, poller, limiter, "none")) }
            val h = Json.parseToJsonElement(client.get("/health").bodyAsText()).jsonObject
            assertEquals("degraded", h["status"]!!.jsonPrimitive.content)
            assertEquals(1, h["staleDataCount"]!!.jsonPrimitive.int)
            val fingrid = h["fingrid"]!!.jsonObject
            assertEquals(listOf(260), fingrid["staleData"]!!.jsonArray.map { it.jsonPrimitive.int })
            assertTrue(fingrid["staleDatasets"]!!.jsonArray.isEmpty())
            val d260 = h["datasets"]!!.jsonObject["260"]!!.jsonObject
            assertTrue(d260["dataStale"]!!.jsonPrimitive.boolean)
            assertEquals(90, d260["dataAgeMinutes"]!!.jsonPrimitive.int)
            assertEquals(75, d260["maxAgeMinutes"]!!.jsonPrimitive.int)
            assertFalse(h["datasets"]!!.jsonObject["87"]!!.jsonObject["dataStale"]!!.jsonPrimitive.boolean)
            assertTrue("dataAheadMinutes" in h["datasets"]!!.jsonObject["245"]!!.jsonObject)
        }
    }
}
