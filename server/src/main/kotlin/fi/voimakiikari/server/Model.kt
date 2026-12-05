package fi.voimakiikari.server

import java.time.Instant

/** One value of a series. [start] is the start of the period it covers, in UTC. */
data class Point(val start: Instant, val value: Double)

enum class PriceType(val db: String) { DAY_AHEAD("day-ahead"), IMBALANCE("imbalance") }

data class PricePoint(val start: Instant, val end: Instant, val eurMwh: Double, val type: PriceType = PriceType.DAY_AHEAD)
