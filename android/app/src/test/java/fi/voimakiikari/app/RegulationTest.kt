package fi.voimakiikari.app

import fi.voimakiikari.app.domain.Points
import fi.voimakiikari.app.domain.regulationSeries
import org.junit.Assert.assertEquals
import org.junit.Test

class RegulationTest {
    private fun p(vararg pairs: Pair<Long, Double>) =
        Points(pairs.map { it.first }.toLongArray(), pairs.map { it.second }.toDoubleArray())

    @Test
    fun addsDirectToScheduledInTheSameQuarterAsPositiveMw() {
        val r = regulationSeries(p(0L to -20.0, 900L to -5.0), p(900L to -10.0, 1800L to -3.0))
        assertEquals(listOf(0L, 900L, 1800L), r.t.toList())
        assertEquals(listOf(20.0, 15.0, 3.0), r.v.toList())
    }
}
