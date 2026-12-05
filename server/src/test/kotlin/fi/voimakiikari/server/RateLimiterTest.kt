package fi.voimakiikari.server

import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RateLimiterTest {
    private val clock = MutableClock(Instant.parse("2026-12-05T10:00:00Z"))
    private val slept = mutableListOf<Duration>()
    private fun limiter(budget: Int = 100) =
        RateLimiter(Duration.ofSeconds(2), budget, clock) { d -> slept += d; clock.advance(d) }

    @Test
    fun spacesCallsTwoSecondsApart() = runTest {
        val l = limiter()
        l.acquire()
        l.acquire()
        clock.advance(Duration.ofMillis(500))
        l.acquire()
        assertEquals(listOf(Duration.ofSeconds(2), Duration.ofMillis(1500)), slept)
    }

    @Test
    fun noWaitWhenEnoughTimeHasPassed() = runTest {
        val l = limiter()
        l.acquire()
        clock.advance(Duration.ofSeconds(3))
        l.acquire()
        assertEquals(emptyList(), slept)
    }

    @Test
    fun stopsAtTheDailyBudgetAndRecoversAfter24h() = runTest {
        val l = limiter(budget = 3)
        repeat(3) { l.acquire() }
        val e = assertFailsWith<BudgetExhaustedException> { l.acquire() }
        assertEquals(Instant.parse("2026-12-06T10:00:00Z"), e.retryAt)
        clock.now = e.retryAt.plusSeconds(1)
        l.acquire()
        assertEquals(3, l.callsInLast24h())
    }

    @Test
    fun spacesFromTheEndOfASlowResponse() = runTest {
        val l = limiter()
        l.acquire()
        clock.advance(Duration.ofMillis(1_500)) // the response takes 1.5 s
        l.finished()
        l.acquire()
        assertEquals(listOf(Duration.ofSeconds(2)), slept)
    }

    @Test
    fun countsSpacingFromTheResponseEvenWhenFast() = runTest {
        val l = limiter()
        l.acquire()
        clock.advance(Duration.ofMillis(300))
        l.finished()
        clock.advance(Duration.ofMillis(200))
        l.acquire()
        assertEquals(listOf(Duration.ofMillis(1_800)), slept)
    }
}
