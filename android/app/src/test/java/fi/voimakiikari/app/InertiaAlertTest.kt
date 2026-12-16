package fi.voimakiikari.app

import fi.voimakiikari.app.domain.InertiaAlertState
import fi.voimakiikari.app.domain.InertiaLevel
import fi.voimakiikari.app.domain.inertiaAlert
import fi.voimakiikari.app.domain.inertiaLevel
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InertiaAlertTest {
    private fun at(minute: Long): Instant = Instant.parse("2026-07-01T00:00:00Z").plusSeconds(minute * 60)

    /** Feeds 15-minute values and returns the level alerted for each, or null. */
    private fun run(values: List<Double>, start: InertiaAlertState = InertiaAlertState()): List<InertiaLevel?> {
        var state = start
        return values.mapIndexed { i, gws ->
            val m = i * 15L
            val d = inertiaAlert(state, gws, at(m), stale = false, now = at(m + 2))
            state = d.state
            d.alert
        }
    }

    @Test
    fun levelBoundaries() {
        assertEquals(InertiaLevel.NORMAL, inertiaLevel(150.0))
        assertEquals(InertiaLevel.LOW, inertiaLevel(149.9))
        assertEquals(InertiaLevel.LOW, inertiaLevel(120.0))
        assertEquals(InertiaLevel.VERY_LOW, inertiaLevel(119.9))
    }

    @Test
    fun hoveringAroundLowAlertsOnce() {
        val alerts = run(listOf(170.0, 149.0, 151.0, 148.0, 155.0, 147.0))
        assertEquals(listOf(null, InertiaLevel.LOW, null, null, null, null), alerts)
    }

    @Test
    fun escalationAlertsInsideCooldown() {
        val alerts = run(listOf(160.0, 145.0, 125.0, 118.0, 121.0, 115.0))
        assertEquals(listOf(null, InertiaLevel.LOW, null, InertiaLevel.VERY_LOW, null, null), alerts)
    }

    @Test
    fun rearmsAfterMarginAndCooldown() {
        // Low at 0:15, back to 160 at 0:30, low again 3 h later.
        val values = listOf(170.0, 140.0, 160.0) + List(12) { 165.0 } + listOf(140.0)
        val alerts = run(values)
        assertEquals(InertiaLevel.LOW, alerts[1])
        assertEquals(InertiaLevel.LOW, alerts.last())
        assertEquals(2, alerts.count { it != null })
    }

    @Test
    fun dropInsideCooldownStaysQuietUntilRearmed() {
        val alerts = run(listOf(170.0, 140.0, 165.0, 140.0) + List(14) { 140.0 })
        assertEquals(1, alerts.count { it != null })
    }

    @Test
    fun veryLowRearmsToLowAt130() {
        val alerts = run(listOf(160.0, 115.0, 131.0, 118.0))
        // 118 is VERY_LOW again after re-arming at 131, but the same level within 3 h: quiet.
        assertEquals(listOf(null, InertiaLevel.VERY_LOW, null, null), alerts)
    }

    @Test
    fun staleOrRepeatedValueChangesNothing() {
        val start = InertiaAlertState()
        assertEquals(start, inertiaAlert(start, 100.0, at(0), stale = true, now = at(1)).state)
        assertNull(inertiaAlert(start, null, at(0), stale = false, now = at(1)).alert)
        val seen = inertiaAlert(start, 160.0, at(0), false, at(1)).state
        assertNull(inertiaAlert(seen, 100.0, at(0), false, at(2)).alert)
    }

    @Test
    fun firstValueBelowLowAlerts() {
        assertEquals(InertiaLevel.VERY_LOW, run(listOf(110.0)).single())
    }
}
