package fi.voimakiikari.app.domain

/** Grid states Fingrid reports in dataset 209, as the server names them. */
val KnownGridStates: Set<String> = setOf("normal", "endangered", "disturbance", "blackout", "restoring")

/** Something about the power system that deserves a phone notification. */
sealed interface GridAlert {
    /** The state is [state], which is not normal; [previous] is the state notified before, if any. */
    data class NotNormal(val state: String, val previous: String?) : GridAlert

    /** The state went back to normal from [previous]. */
    data class BackToNormal(val previous: String) : GridAlert
}

/** What to notify, if anything, and the state to remember for the next check. */
data class AlertDecision(val remember: String?, val alert: GridAlert?)

/**
 * Compares the grid state last seen by the alerts ([remembered]) with the current one.
 * A stale, missing or unknown state changes nothing, so a server outage never looks like a
 * change. The first state ever seen only alerts if it is not normal.
 */
fun gridStateAlert(remembered: String?, current: String?, stale: Boolean): AlertDecision {
    if (stale || current == null || current !in KnownGridStates || current == remembered) {
        return AlertDecision(remembered, null)
    }
    val alert = when {
        current != "normal" -> GridAlert.NotNormal(current, remembered)
        remembered != null -> GridAlert.BackToNormal(remembered)
        else -> null
    }
    return AlertDecision(current, alert)
}

/** The normal Nordic frequency band, in Hz. */
val NormalFrequencyHz: ClosedFloatingPointRange<Double> = 49.9..50.1

/**
 * Frequency must come back inside this narrower band before a new alert can fire, so a value
 * that hovers around 49.9 Hz alerts once, not on every check.
 */
val FrequencyRearmHz: ClosedFloatingPointRange<Double> = 49.92..50.08

/** At least this long between two frequency alerts, however the value moves. */
val FrequencyAlertCooldown: java.time.Duration = java.time.Duration.ofMinutes(30)

/** What the frequency alert remembers between checks. */
data class FrequencyAlertState(
    /** True when the next deviation may alert. */
    val armed: Boolean = true,
    val lastAlertAt: java.time.Instant? = null,
    /** Start time of the last value checked, so one value is never counted twice. */
    val lastValueAt: java.time.Instant? = null,
)

data class FrequencyDecision(val state: FrequencyAlertState, val alertHz: Double?)

/**
 * Alerts when the frequency [hz] measured at [at] is outside [NormalFrequencyHz]. After an
 * alert it stays quiet until the value has come back inside [FrequencyRearmHz] and
 * [FrequencyAlertCooldown] has passed. Stale or missing values change nothing.
 */
fun frequencyAlert(
    state: FrequencyAlertState,
    hz: Double?,
    at: java.time.Instant?,
    stale: Boolean,
    now: java.time.Instant,
): FrequencyDecision {
    if (stale || hz == null || at == null || at == state.lastValueAt) return FrequencyDecision(state, null)
    val seen = state.copy(lastValueAt = at)
    if (hz in FrequencyRearmHz) return FrequencyDecision(seen.copy(armed = true), null)
    if (hz in NormalFrequencyHz) return FrequencyDecision(seen, null)
    val cooledDown = state.lastAlertAt == null ||
        java.time.Duration.between(state.lastAlertAt, now) >= FrequencyAlertCooldown
    if (!state.armed || !cooledDown) return FrequencyDecision(seen, null)
    return FrequencyDecision(seen.copy(armed = false, lastAlertAt = now), hz)
}

/**
 * Nordic inertia levels for the kinetic energy of dataset 260. Yellow below 150 GWs and red
 * below 120 GWs, the two FCR-D design levels in the Nordic TSOs' 2025 report "Requirements for
 * minimum inertia in the Nordic power system". No TSO publishes an official alert level.
 */
enum class InertiaLevel { NORMAL, LOW, VERY_LOW }

const val InertiaLowGws: Double = 150.0
const val InertiaVeryLowGws: Double = 120.0

/** Inertia must climb this far back above a level before that level can alert again. */
const val InertiaRearmMarginGws: Double = 10.0

/** At least this long between two inertia alerts of the same level; a worse level may alert sooner. */
val InertiaAlertCooldown: java.time.Duration = java.time.Duration.ofHours(3)

fun inertiaLevel(gws: Double): InertiaLevel = when {
    gws < InertiaVeryLowGws -> InertiaLevel.VERY_LOW
    gws < InertiaLowGws -> InertiaLevel.LOW
    else -> InertiaLevel.NORMAL
}

/** What the inertia alert remembers between checks. */
data class InertiaAlertState(
    /** The worst level notified (or passed over quietly) that has not yet re-armed. */
    val notified: InertiaLevel = InertiaLevel.NORMAL,
    val lastAlertLevel: InertiaLevel? = null,
    val lastAlertAt: java.time.Instant? = null,
    /** Start time of the last value checked, so one value is never counted twice. */
    val lastValueAt: java.time.Instant? = null,
)

data class InertiaDecision(val state: InertiaAlertState, val alert: InertiaLevel?)

/**
 * Alerts when the inertia [gws] measured at [at] falls to a level worse than the one already
 * notified. A notified level re-arms once the value is [InertiaRearmMarginGws] above its
 * threshold, so a value hovering around 150 GWs alerts once. Within [InertiaAlertCooldown] of
 * an alert only a worse level alerts; a drop held back by the cooldown stays quiet until the
 * value re-arms. Stale or missing values change nothing.
 */
fun inertiaAlert(
    state: InertiaAlertState,
    gws: Double?,
    at: java.time.Instant?,
    stale: Boolean,
    now: java.time.Instant,
): InertiaDecision {
    if (stale || gws == null || at == null || at == state.lastValueAt) return InertiaDecision(state, null)
    var notified = state.notified
    if (notified == InertiaLevel.VERY_LOW && gws >= InertiaVeryLowGws + InertiaRearmMarginGws) notified = InertiaLevel.LOW
    if (notified == InertiaLevel.LOW && gws >= InertiaLowGws + InertiaRearmMarginGws) notified = InertiaLevel.NORMAL
    val seen = state.copy(notified = notified, lastValueAt = at)
    val level = inertiaLevel(gws)
    if (level <= notified) return InertiaDecision(seen, null)
    val coolingDown = state.lastAlertAt != null && state.lastAlertLevel != null &&
        level <= state.lastAlertLevel &&
        java.time.Duration.between(state.lastAlertAt, now) < InertiaAlertCooldown
    if (coolingDown) return InertiaDecision(seen.copy(notified = level), null)
    return InertiaDecision(seen.copy(notified = level, lastAlertLevel = level, lastAlertAt = now), level)
}
