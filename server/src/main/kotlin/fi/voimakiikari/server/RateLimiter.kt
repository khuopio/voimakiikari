package fi.voimakiikari.server

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant

class BudgetExhaustedException(val retryAt: Instant) : Exception("Fingrid daily call budget used up until $retryAt")

/**
 * Enforces Fingrid's limits for one API key: a minimum spacing between calls and
 * a cap on calls in any rolling 24 hours. Every Fingrid request, including each
 * page of a paginated response, must call [acquire] first.
 */
class RateLimiter(
    private val spacing: Duration,
    private val dailyBudget: Int,
    private val clock: Clock,
    private val sleep: suspend (Duration) -> Unit = { delay(it.toMillis()) },
) {
    private val mutex = Mutex()
    private var lastCall: Instant? = null
    private val window = ArrayDeque<Instant>()

    suspend fun acquire() = mutex.withLock {
        val now = clock.instant()
        trim(now)
        if (window.size >= dailyBudget) {
            throw BudgetExhaustedException(window.first().plus(Duration.ofDays(1)))
        }
        lastCall?.let { last ->
            val wait = Duration.between(now, last.plus(spacing))
            if (!wait.isNegative && !wait.isZero) sleep(wait)
        }
        val callTime = clock.instant()
        lastCall = callTime
        window.addLast(callTime)
    }

    suspend fun callsInLast24h(): Int = mutex.withLock {
        trim(clock.instant())
        window.size
    }

    private fun trim(now: Instant) {
        val cutoff = now.minus(Duration.ofDays(1))
        while (window.isNotEmpty() && !window.first().isAfter(cutoff)) window.removeFirst()
    }
}
