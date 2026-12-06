package fi.voimakiikari.app

import fi.voimakiikari.app.domain.FrequencyAlertState
import fi.voimakiikari.app.domain.GridAlert
import fi.voimakiikari.app.domain.frequencyAlert
import fi.voimakiikari.app.domain.gridStateAlert
import java.time.Duration
import java.time.Instant
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class GridStateAlertTest {
    @Test
    fun firstNormalStateIsRememberedQuietly() {
        val d = gridStateAlert(null, "normal", stale = false)
        assertEquals("normal", d.remember)
        assertNull(d.alert)
    }

    @Test
    fun firstAbnormalStateAlerts() {
        assertEquals(GridAlert.NotNormal("endangered", null), gridStateAlert(null, "endangered", false).alert)
    }

    @Test
    fun leavingNormalAlerts() {
        val d = gridStateAlert("normal", "disturbance", false)
        assertEquals(GridAlert.NotNormal("disturbance", "normal"), d.alert)
        assertEquals("disturbance", d.remember)
    }

    @Test
    fun changeBetweenAbnormalStatesAlerts() {
        assertEquals(GridAlert.NotNormal("blackout", "disturbance"), gridStateAlert("disturbance", "blackout", false).alert)
    }

    @Test
    fun returningToNormalAlerts() {
        assertEquals(GridAlert.BackToNormal("restoring"), gridStateAlert("restoring", "normal", false).alert)
    }

    @Test
    fun sameStateIsQuiet() {
        assertNull(gridStateAlert("endangered", "endangered", false).alert)
    }

    @Test
    fun staleMissingOrUnknownStateChangesNothing() {
        for ((current, stale) in listOf("disturbance" to true, null to false, "mystery" to false)) {
            val d = gridStateAlert("normal", current, stale)
            assertNull(d.alert)
            assertEquals("normal", d.remember)
        }
    }
}

class FrequencyAlertTest {
    private val t0 = Instant.parse("2026-12-06T12:00:00Z")
    private fun at(min: Long) = t0.plus(Duration.ofMinutes(min))

    /** Feeds one value per three minutes and returns the minutes at which alerts fired. */
    private fun run(values: List<Double>): List<Long> {
        var state = FrequencyAlertState()
        val fired = mutableListOf<Long>()
        values.forEachIndexed { i, hz ->
            val m = i * 3L
            val d = frequencyAlert(state, hz, at(m), stale = false, now = at(m + 1))
            state = d.state
            if (d.alertHz != null) fired += m
        }
        return fired
    }

    @Test
    fun normalValuesAreQuiet() {
        assertEquals(emptyList<Long>(), run(listOf(50.0, 49.95, 50.05, 49.91, 50.09)))
    }

    @Test
    fun deviationAlertsOnceWhileItLasts() {
        assertEquals(listOf(3L), run(listOf(50.0, 49.88, 49.85, 49.89, 49.87)))
    }

    @Test
    fun hoveringAroundTheLimitDoesNotRearm() {
        // 49.91 is inside the normal band but not back near 50 Hz.
        assertEquals(listOf(0L), run(listOf(49.89, 49.91, 49.89, 49.91, 49.89, 49.91, 49.89, 49.91, 49.89, 49.91, 49.89, 49.91, 49.89)))
    }

    @Test
    fun newDeviationAfterRecoveryAndCooldownAlertsAgain() {
        val values = listOf(49.88) + List(10) { 50.0 } + listOf(50.12)
        assertEquals(listOf(0L, 33L), run(values))
    }

    @Test
    fun newDeviationWithinCooldownWaitsForIt() {
        // Recovers at 3 min, deviates again at 6 min: quiet until 30 minutes after the first alert.
        val values = listOf(49.88, 50.0, 49.88, 49.88, 49.88, 49.88, 49.88, 49.88, 49.88, 49.88, 49.88, 49.88)
        assertEquals(listOf(0L, 30L), run(values))
    }

    @Test
    fun staleOrRepeatedValueChangesNothing() {
        val start = FrequencyAlertState()
        assertEquals(start, frequencyAlert(start, 49.5, at(0), stale = true, now = at(1)).state)
        val seen = FrequencyAlertState(armed = false, lastAlertAt = at(0), lastValueAt = at(0))
        assertNull(frequencyAlert(seen.copy(armed = true, lastAlertAt = null), 49.5, at(0), false, at(60)).alertHz)
    }
}
