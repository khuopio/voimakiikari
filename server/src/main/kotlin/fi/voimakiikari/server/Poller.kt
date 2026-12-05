package fi.voimakiikari.server

import fi.voimakiikari.registry.Dataset
import fi.voimakiikari.registry.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Polls Fingrid in tiers. Calls are strictly sequential; the [RateLimiter] inside
 * [FingridClient] spaces them and enforces the daily budget.
 *
 * Every dataset starts due, so the first round is the backfill: a measured series
 * with nothing stored asks for the last 48 h, and one with stored data asks from its
 * newest stored sample, which also fills any gap left by a restart.
 */
class Poller(
    private val datasets: List<Dataset>,
    private val client: FingridClient,
    private val store: Store,
    private val clock: Clock,
    private val sleep: suspend (Duration) -> Unit = { delay(it.toMillis()) },
) {
    private val log = LoggerFactory.getLogger(Poller::class.java)
    private val nextDue = ConcurrentHashMap<Int, Instant>()
    private val lastSuccess = ConcurrentHashMap<Int, Instant>()
    private val lastError = ConcurrentHashMap<Int, String>()
    private var backoff: Duration = INITIAL_BACKOFF

    init {
        val now = clock.instant()
        datasets.forEach { nextDue[it.id] = now }
    }

    suspend fun run() {
        while (coroutineContext.isActive) {
            val next = nextDataset()
            val wait = Duration.between(clock.instant(), nextDue.getValue(next.id))
            if (wait > Duration.ZERO) {
                sleep(minOf(wait, Duration.ofSeconds(5)))
                continue
            }
            pollOnce(next)
        }
    }

    /** The most overdue dataset; ties go to the faster tier. */
    internal fun nextDataset(): Dataset =
        datasets.minWith(compareBy<Dataset>({ nextDue.getValue(it.id) }, { it.tier.ordinal }, { it.id }))

    internal suspend fun pollOnce(ds: Dataset) {
        val now = clock.instant()
        val interval = Duration.ofMinutes(ds.tier.intervalMinutes.toLong())
        try {
            val (start, end) = window(ds, now)
            val points = client.fetch(ds.id, start, end)
            when (ds.kind) {
                Kind.MEASURED -> store.upsertSamples(ds.id, points)
                Kind.FORECAST -> store.upsertForecasts(ds.id, points, now)
            }
            lastSuccess[ds.id] = clock.instant()
            lastError.remove(ds.id)
            backoff = INITIAL_BACKOFF
            nextDue[ds.id] = advance(nextDue.getValue(ds.id), interval, clock.instant())
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitedException) {
            val wait = e.retryAfter ?: backoff
            backoff = minOf(backoff.multipliedBy(2), MAX_BACKOFF)
            log.warn("Fingrid rate limit hit on dataset {}; pausing {}", ds.id, wait)
            lastError[ds.id] = "429"
            sleep(wait)
        } catch (e: BudgetExhaustedException) {
            log.warn("Daily Fingrid budget used up; pausing until {}", e.retryAt)
            lastError[ds.id] = "budget"
            sleep(maxOf(Duration.between(clock.instant(), e.retryAt), Duration.ofSeconds(1)))
        } catch (e: Exception) {
            log.warn("Polling dataset {} failed: {}", ds.id, e.message)
            lastError[ds.id] = e.message?.take(200) ?: e.javaClass.simpleName
            // Try again after one interval; do not hammer a failing dataset.
            nextDue[ds.id] = now.plus(interval)
        }
    }

    internal fun window(ds: Dataset, now: Instant): Pair<Instant, Instant> {
        val retentionStart = now.minus(RETENTION)
        return when (ds.kind) {
            Kind.MEASURED -> {
                val from = store.lastSampleTime(ds.id)?.takeIf { it.isAfter(retentionStart) } ?: retentionStart
                from to now
            }
            Kind.FORECAST -> {
                val from = if (lastSuccess.containsKey(ds.id)) now.minus(Duration.ofHours(6)) else retentionStart
                from to now.plus(FORECAST_HORIZON)
            }
        }
    }

    fun status(): Map<Int, DatasetStatus> = datasets.associate {
        it.id to DatasetStatus(lastSuccess[it.id], nextDue[it.id], lastError[it.id])
    }

    data class DatasetStatus(val lastSuccess: Instant?, val nextDue: Instant?, val lastError: String?)

    companion object {
        val RETENTION: Duration = Duration.ofHours(48)
        val FORECAST_HORIZON: Duration = Duration.ofHours(48)
        private val INITIAL_BACKOFF: Duration = Duration.ofSeconds(30)
        private val MAX_BACKOFF: Duration = Duration.ofMinutes(10)

        /** Next slot on the dataset's own grid, skipping slots that were missed. */
        fun advance(due: Instant, interval: Duration, now: Instant): Instant {
            var next = due.plus(interval)
            while (!next.isAfter(now)) next = next.plus(interval)
            return next
        }
    }
}
