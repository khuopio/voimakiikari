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
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Polls Fingrid in tiers. Calls are strictly sequential; the [RateLimiter] inside
 * [FingridClient] spaces them and enforces the daily budget.
 *
 * Every dataset starts due, so the first round is the backfill: a measured series
 * with nothing stored asks for the last 48 h, and one with stored data asks from its
 * newest stored sample, which also fills any gap left by a restart.
 *
 * Logging: failures are logged when they happen, a dataset that recovers is logged
 * once, and an hourly summary line gives the counts, so a quiet log means all is well.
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
    private val startedAt: Instant = clock.instant()

    /** Counts since start; the hourly summary logs the difference. */
    val counters = Counters()
    private var lastSummaryAt: Instant = startedAt
    private var lastSummary = counters.snapshot()

    @Volatile var pausedUntil: Instant? = null
        private set

    @Volatile var lastRateLimitAt: Instant? = null
        private set

    @Volatile var lastQuotaAt: Instant? = null
        private set

    init {
        datasets.forEach { nextDue[it.id] = startedAt }
    }

    suspend fun run() {
        while (coroutineContext.isActive) {
            maybeLogSummary()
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
            counters.ok.incrementAndGet()
            lastSuccess[ds.id] = clock.instant()
            lastError.remove(ds.id)?.let { log.info("Dataset {} recovered (last error: {})", ds.id, it) }
            backoff = INITIAL_BACKOFF
            pausedUntil = null
            nextDue[ds.id] = advance(nextDue.getValue(ds.id), interval, clock.instant())
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitedException) {
            val wait = e.retryAfter ?: backoff
            backoff = minOf(backoff.multipliedBy(2), MAX_BACKOFF)
            counters.rateLimited.incrementAndGet()
            lastRateLimitAt = clock.instant()
            log.warn("Fingrid 429 on dataset {}; pausing {} (Retry-After {})", ds.id, wait, e.retryAfter ?: "none")
            lastError[ds.id] = "429"
            pause(wait)
        } catch (e: QuotaExceededException) {
            // Every further call would also be refused and may count against the key, so stop for a while.
            counters.quota.incrementAndGet()
            lastQuotaAt = clock.instant()
            log.error("{}. Daily quota spent or key refused; pausing all Fingrid polling for {}", e.message, QUOTA_PAUSE)
            lastError[ds.id] = "403"
            pause(QUOTA_PAUSE)
        } catch (e: BudgetExhaustedException) {
            counters.budget.incrementAndGet()
            log.warn("Own daily Fingrid budget used up; pausing until {}", e.retryAt)
            lastError[ds.id] = "budget"
            pause(maxOf(Duration.between(clock.instant(), e.retryAt), Duration.ofSeconds(1)))
        } catch (e: Exception) {
            counters.failed.incrementAndGet()
            log.warn("Polling dataset {} failed: {}", ds.id, e.message)
            lastError[ds.id] = e.message?.take(200) ?: e.javaClass.simpleName
            // Try again after one interval; do not hammer a failing dataset.
            nextDue[ds.id] = now.plus(interval)
        }
    }

    private suspend fun pause(wait: Duration) {
        pausedUntil = clock.instant().plus(wait)
        sleep(wait)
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

    /**
     * Datasets with no success for three of their intervals (counted from start-up
     * for one that has never succeeded). These are what /health reports as degraded.
     */
    fun staleDatasets(now: Instant = clock.instant()): List<Int> = datasets.filter { ds ->
        val limit = Duration.ofMinutes(ds.tier.intervalMinutes.toLong() * STALE_INTERVALS)
        val since = lastSuccess[ds.id] ?: startedAt
        Duration.between(since, now) > limit
    }.map { it.id }

    /**
     * Datasets whose newest stored data is older than [DataFreshness] allows, even if
     * fetches are working. Reported separately from [staleDatasets] in /health.
     */
    fun staleData(now: Instant = clock.instant()): List<Int> =
        dataFreshness(now).filterValues { it.stale }.keys.toList()

    fun dataFreshness(now: Instant = clock.instant()): Map<Int, Freshness> = datasets.associate {
        it.id to DataFreshness.check(it, store, now, everFetched = lastSuccess.containsKey(it.id))
    }

    internal fun maybeLogSummary(now: Instant = clock.instant()) {
        if (Duration.between(lastSummaryAt, now) < SUMMARY_EVERY) return
        val c = counters.snapshot()
        val d = c - lastSummary
        val stale = staleDatasets(now)
        val oldData = staleData(now)
        val line = "Fingrid last hour: ${d.ok} ok, ${d.failed} failed, ${d.rateLimited} x 429, ${d.quota} x 403, " +
            "${d.budget} budget stops; stale datasets: ${if (stale.isEmpty()) "none" else stale.joinToString(",")}; " +
            "old data: ${if (oldData.isEmpty()) "none" else oldData.joinToString(",")}"
        val quiet = d.failed + d.rateLimited + d.quota + d.budget == 0L && stale.isEmpty() && oldData.isEmpty()
        if (quiet) log.info(line) else log.warn(line)
        lastSummary = c
        lastSummaryAt = now
    }

    data class DatasetStatus(val lastSuccess: Instant?, val nextDue: Instant?, val lastError: String?)

    class Counters {
        val ok = AtomicLong()
        val failed = AtomicLong()
        val rateLimited = AtomicLong()
        val quota = AtomicLong()
        val budget = AtomicLong()

        fun snapshot() = Snapshot(ok.get(), failed.get(), rateLimited.get(), quota.get(), budget.get())

        data class Snapshot(val ok: Long, val failed: Long, val rateLimited: Long, val quota: Long, val budget: Long) {
            operator fun minus(o: Snapshot) =
                Snapshot(ok - o.ok, failed - o.failed, rateLimited - o.rateLimited, quota - o.quota, budget - o.budget)
        }
    }

    companion object {
        /** How far back a series with nothing newer stored is asked for, and `/history` is unaveraged by default. */
        val RETENTION: Duration = Duration.ofHours(48)
        val FORECAST_HORIZON: Duration = Duration.ofHours(48)
        private val INITIAL_BACKOFF: Duration = Duration.ofSeconds(30)
        private val MAX_BACKOFF: Duration = Duration.ofMinutes(10)
        val QUOTA_PAUSE: Duration = Duration.ofMinutes(30)
        private val SUMMARY_EVERY: Duration = Duration.ofHours(1)
        private const val STALE_INTERVALS = 3

        /** Next slot on the dataset's own grid, skipping slots that were missed. */
        fun advance(due: Instant, interval: Duration, now: Instant): Instant {
            var next = due.plus(interval)
            while (!next.isAfter(now)) next = next.plus(interval)
            return next
        }
    }
}
