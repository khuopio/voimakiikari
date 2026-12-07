package fi.voimakiikari.app.domain

import kotlin.math.abs

/** Registry keys of the activated mFRR balancing regulation series (säätösähkö). */
val REGULATION_KEYS: List<String> = listOf("reg.upSA", "reg.upDA", "reg.downSA", "reg.downDA")

/**
 * Activated regulation per quarter hour as positive MW: scheduled activation plus any direct
 * activation in the same quarter hour. Fingrid publishes downward values as negative.
 */
fun regulationSeries(scheduled: Points, direct: Points): Points {
    val times = (scheduled.t.asIterable() + direct.t.asIterable()).toSortedSet().toLongArray()
    val values = DoubleArray(times.size) { i ->
        val s = scheduled.nearestIndex(times[i], maxDistanceSeconds = 0)
        val d = direct.nearestIndex(times[i], maxDistanceSeconds = 0)
        (if (s >= 0) abs(scheduled.v[s]) else 0.0) + (if (d >= 0) abs(direct.v[d]) else 0.0)
    }
    return Points(times, values)
}
