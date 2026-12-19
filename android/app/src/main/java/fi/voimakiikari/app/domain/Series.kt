package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.History
import fi.voimakiikari.app.data.HistorySeries

/** One series' points, oldest first, with missing values dropped. */
class Points(val t: LongArray, val v: DoubleArray) {
    val size: Int get() = t.size
    val last: Double? get() = if (size > 0) v[size - 1] else null

    /** Latest value minus the one before it: the change over one period (3 minutes for real-time series). */
    val lastChange: Double? get() = if (size >= 2) v[size - 1] - v[size - 2] else null

    /** Latest value minus the value [seconds] before it, for series published more often than every 3 minutes. */
    fun changeOver(seconds: Long): Double? {
        if (size < 2) return null
        val before = valueAt(t[size - 1] - seconds, maxAgeSeconds = seconds) ?: return null
        return v[size - 1] - before
    }

    /** Index of the point closest in time to [epochSecond], or -1 if none is within [maxDistanceSeconds]. */
    fun nearestIndex(epochSecond: Long, maxDistanceSeconds: Long = Long.MAX_VALUE): Int {
        if (size == 0) return -1
        var lo = 0
        var hi = size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] < epochSecond) lo = mid + 1 else hi = mid
        }
        // lo is the first point at or after epochSecond (or the last point); compare with the one before.
        val best = if (lo > 0 && epochSecond - t[lo - 1] <= kotlin.math.abs(t[lo] - epochSecond)) lo - 1 else lo
        return if (kotlin.math.abs(t[best] - epochSecond) <= maxDistanceSeconds) best else -1
    }

    fun since(epochSecond: Long): Points {
        val from = t.indexOfFirst { it >= epochSecond }.let { if (it < 0) size else it }
        return Points(t.copyOfRange(from, size), v.copyOfRange(from, size))
    }

    /** The points at or before [epochSecond]. */
    fun until(epochSecond: Long): Points {
        val end = t.indexOfFirst { it > epochSecond }.let { if (it < 0) size else it }
        return Points(t.copyOfRange(0, end), v.copyOfRange(0, end))
    }

    /** Value in force at [epochSecond]: the latest point at or before it, if not older than [maxAgeSeconds]. */
    fun valueAt(epochSecond: Long, maxAgeSeconds: Long): Double? {
        var lo = 0
        var hi = size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] <= epochSecond) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (found < 0 || epochSecond - t[found] > maxAgeSeconds) return null
        return v[found]
    }

    companion object {
        val EMPTY = Points(LongArray(0), DoubleArray(0))
    }
}

fun HistorySeries.points(): Points {
    val n = minOf(t.size, v.size)
    val ts = ArrayList<Long>(n)
    val vs = ArrayList<Double>(n)
    for (i in 0 until n) {
        val value = v[i] ?: continue
        ts += t[i]
        vs += value
    }
    return Points(ts.toLongArray(), vs.toDoubleArray())
}

fun History?.points(key: String): Points = this?.series?.get(key)?.points() ?: Points.EMPTY
