package fi.voimakiikari.server

import fi.voimakiikari.registry.Dataset
import fi.voimakiikari.registry.Kind
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * How old the newest stored data is, as opposed to whether the last fetch worked.
 * Fingrid can keep answering 200 while a series stops updating (dataset 260 stopped
 * at 18:45 Finnish time on 16.12.2026 and /health still said ok), so /health checks both.
 *
 * Measured series: the newest sample's period end must be within [maxAge] of now.
 * Forecast series: the newest forecast period must reach at least [minAhead] past now,
 * so a forecast that is no longer refreshed is caught when its horizon runs down.
 */
data class FreshnessRule(val maxAge: Duration? = null, val minAhead: Duration? = null) {
    /** True for series that are not checked at all. */
    val exempt: Boolean get() = maxAge == null && minAhead == null
}

data class Freshness(
    val newest: Instant?,
    /** Measured: minutes since the newest period ended. Forecast: minutes the newest period is ahead of now (negative if behind). */
    val minutes: Long?,
    val limitMinutes: Long?,
    val stale: Boolean,
)

object DataFreshness {
    /** Extra slack on top of the polling interval and period for Fingrid's normal publishing delay. */
    val GRACE: Duration = Duration.ofMinutes(30)

    /**
     * Per-dataset exceptions to the default rule, from what the live server stored in December 2026.
     * Revisit if a series keeps showing up as stale while Fingrid's own page shows it is fine.
     */
    private val overrides: Map<Int, FreshnessRule> = mapOf(
        // Russia flow: no trade since 2022, Fingrid publishes nothing.
        195 to FreshnessRule(),
        // FCR-N energy prices are published 1–2 h after the quarter hour.
        420 to FreshnessRule(maxAge = Duration.ofHours(4)),
        421 to FreshnessRule(maxAge = Duration.ofHours(4)),
        // Installed battery and wind capacity change rarely and are not published every hour.
        424 to FreshnessRule(maxAge = Duration.ofHours(36)),
        268 to FreshnessRule(maxAge = Duration.ofHours(36)),
        // These forecasts reach about 48 h ahead (our fetch horizon) and are refreshed every 15 min.
        245 to FreshnessRule(minAhead = Duration.ofHours(36)),
        248 to FreshnessRule(minAhead = Duration.ofHours(36)),
        241 to FreshnessRule(minAhead = Duration.ofHours(36)),
    )

    fun rule(ds: Dataset): FreshnessRule = overrides[ds.id] ?: when (ds.kind) {
        // Two missed polls, one period, and the grace: 39 min for 3-min series, 75 min for 15-min ones.
        Kind.MEASURED -> FreshnessRule(
            maxAge = Duration.ofMinutes(2L * ds.tier.intervalMinutes + ds.periodMin).plus(GRACE),
        )
        // Capacities and the consumption forecast reach only to the end of the day (CET) until
        // the next day is published, so only ask that they still cover the current period.
        Kind.FORECAST -> FreshnessRule(minAhead = Duration.ZERO)
    }

    /**
     * [everFetched] says whether the poller has had a successful fetch for this dataset since
     * start-up; an empty series is only stale once a fetch has worked and still brought nothing.
     */
    fun check(ds: Dataset, store: Store, now: Instant, everFetched: Boolean): Freshness {
        val rule = rule(ds)
        return when (ds.kind) {
            Kind.MEASURED -> {
                val newest = store.lastSampleTime(ds.id)
                val end = newest?.plus(Duration.ofMinutes(ds.periodMin.toLong()))
                val age = end?.let { Duration.between(it, now) }
                val stale = !rule.exempt && rule.maxAge != null &&
                    (if (age == null) everFetched else age > rule.maxAge)
                Freshness(newest, age?.toMinutes(), rule.maxAge?.toMinutes(), stale)
            }
            Kind.FORECAST -> {
                val newest = store.lastForecastTime(ds.id)
                val end = newest?.plus(Duration.ofMinutes(ds.periodMin.toLong()))
                val ahead = end?.let { Duration.between(now, it) }
                val stale = !rule.exempt && rule.minAhead != null &&
                    (if (ahead == null) everFetched else ahead < rule.minAhead)
                Freshness(newest, ahead?.toMinutes(), rule.minAhead?.toMinutes(), stale)
            }
        }
    }

    /** Helsinki time after which tomorrow's day-ahead prices should be in; ENTSO-E has them by about 14:00. */
    val TOMORROW_PRICES_BY: LocalTime = LocalTime.of(16, 0)

    /**
     * Day-ahead prices are stale when the stored prices do not cover the current hour,
     * or when it is past [TOMORROW_PRICES_BY] in Helsinki and tomorrow is still missing.
     */
    fun checkPrices(store: Store, now: Instant): Freshness {
        val end = store.lastPriceEnd(PriceType.DAY_AHEAD)
        val local = now.atZone(PricePoller.HELSINKI)
        val required = if (local.toLocalTime() >= TOMORROW_PRICES_BY) {
            local.toLocalDate().plusDays(2).atStartOfDay(PricePoller.HELSINKI).toInstant()
        } else {
            now.plus(Duration.ofHours(1))
        }
        val ahead = end?.let { Duration.between(now, it) }
        return Freshness(end, ahead?.toMinutes(), Duration.between(now, required).toMinutes(), end == null || end < required)
    }
}
