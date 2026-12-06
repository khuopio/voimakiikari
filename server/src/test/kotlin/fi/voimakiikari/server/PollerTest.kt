package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PollerTest {
    private val start = Instant.parse("2026-12-05T10:00:00Z")
    private val clock = MutableClock(start)
    private val fake = FakeFingrid()
    private val store = tempStore()
    private val limiter = RateLimiter(Duration.ofMillis(2_100), 9_500, clock) { clock.advance(it) }
    private val client = FingridClient(fake.client, "https://data.fingrid.fi/api", "k", limiter)
    private val poller = Poller(Registry.datasets, client, store, clock) { clock.advance(it) }

    /** Runs the poller's loop body until the clock passes [until]. */
    private suspend fun runUntil(until: Instant) {
        while (clock.now.isBefore(until)) {
            val next = poller.nextDataset()
            val due = poller.status().getValue(next.id).nextDue!!
            if (due.isAfter(clock.now)) clock.now = minOf(due, until) else poller.pollOnce(next)
        }
    }

    @Test
    fun firstRoundBackfills48HoursThenAsksOnlyForNewData() = runTest {
        runUntil(start.plus(Duration.ofMinutes(2)))
        assertEquals(Registry.datasets.size, fake.calls.size, "one call per dataset in the backfill round")
        val firstFlow = fake.calls.first { it.datasetId == 87 }
        assertEquals(start.minus(Duration.ofHours(48)), firstFlow.start)
        assertEquals(961, store.samples(87, start.minus(Duration.ofHours(49)), clock.now).size)

        fake.calls.clear()
        runUntil(clock.now.plus(Duration.ofMinutes(3)))
        val next = fake.calls.first { it.datasetId == 87 }
        assertEquals(start, next.start, "continues from the newest stored sample")
    }

    @Test
    fun tiersPollAtTheirIntervalsAndStayInsideTheRateLimit() = runTest {
        runUntil(start.plus(Duration.ofMinutes(2)))
        fake.calls.clear()
        val roundStart = clock.now
        runUntil(start.plus(Duration.ofHours(1)))
        val counts = fake.calls.groupingBy { it.datasetId }.eachCount()
        val hourly = Registry.datasets.associate { it.id to 60 / it.tier.intervalMinutes }
        for (ds in Registry.datasets) {
            val n = counts[ds.id] ?: 0
            assertTrue(n in hourly.getValue(ds.id) - 1..hourly.getValue(ds.id), "dataset ${ds.id} (${ds.tier}) polled $n times")
        }
        assertTrue(Duration.between(roundStart, clock.now) >= Duration.ofMillis(2_100L * (fake.calls.size - 1)))
        assertTrue(fake.calls.size <= Registry.callsPerDay() / 24, "${fake.calls.size} calls in an hour")
    }

    @Test
    fun forecastsAreStoredAheadAndCapacitiesAreFound() = runTest {
        runUntil(start.plus(Duration.ofMinutes(2)))
        val cap = store.forecastAt(44, start.plus(Duration.ofHours(30)), 15)
        assertNotNull(cap)
        assertEquals(44.0, cap.value)
    }

    @Test
    fun failingDatasetRetriesAfterOneInterval() = runTest {
        fake.failWith = HttpStatusCode.InternalServerError
        poller.pollOnce(Registry.dataset(87)!!)
        val s = poller.status().getValue(87)
        assertNotNull(s.lastError)
        assertEquals(start.plus(Duration.ofMinutes(3)), s.nextDue)
    }

    @Test
    fun rateLimitPausesThePoller() = runTest {
        fake.failWith = HttpStatusCode.TooManyRequests
        val before = clock.now
        poller.pollOnce(Registry.dataset(87)!!)
        assertTrue(Duration.between(before, clock.now) >= Duration.ofSeconds(30))
    }

    @Test
    fun quotaRefusalPausesAllPollingAndIsCounted() = runTest {
        fake.failWith = HttpStatusCode.Forbidden
        val before = clock.now
        poller.pollOnce(Registry.dataset(87)!!)
        assertEquals(before.plus(Poller.QUOTA_PAUSE), poller.pausedUntil)
        assertTrue(Duration.between(before, clock.now) >= Poller.QUOTA_PAUSE)
        assertEquals(1, poller.counters.quota.get())
        assertEquals("403", poller.status().getValue(87).lastError)
        assertNotNull(poller.lastQuotaAt)
    }

    @Test
    fun datasetsGoStaleAfterThreeMissedIntervals() = runTest {
        runUntil(start.plus(Duration.ofMinutes(5)))
        assertTrue(poller.staleDatasets().isEmpty())
        fake.failWith = HttpStatusCode.InternalServerError
        runUntil(start.plus(Duration.ofMinutes(15)))
        assertTrue(87 in poller.staleDatasets(), "a 3-minute series with no success for 10 min is stale")
        assertTrue(poller.counters.failed.get() > 0)
    }

    @Test
    fun advanceSkipsMissedSlots() {
        val due = Instant.parse("2026-12-05T10:00:00Z")
        assertEquals(Instant.parse("2026-12-05T10:09:00Z"), Poller.advance(due, Duration.ofMinutes(3), Instant.parse("2026-12-05T10:07:30Z")))
    }
}
