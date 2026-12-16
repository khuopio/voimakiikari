package fi.voimakiikari.app.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import fi.voimakiikari.app.MainActivity
import fi.voimakiikari.app.R
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.FrequencyAlertState
import fi.voimakiikari.app.domain.GridAlert
import fi.voimakiikari.app.domain.InertiaAlertState
import fi.voimakiikari.app.domain.InertiaLevel
import fi.voimakiikari.app.domain.inertiaAlert
import fi.voimakiikari.app.domain.frequencyAlert
import fi.voimakiikari.app.domain.gridStateAlert
import fi.voimakiikari.app.domain.isStale
import fi.voimakiikari.app.domain.parseInstant
import fi.voimakiikari.app.ui.common.helsinkiClock
import fi.voimakiikari.registry.Registry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Phone notifications about the power system. Every new snapshot, whether the app or the
 * background check fetched it, goes through [onSnapshot]. The background check runs every
 * 15 minutes with WorkManager while alerts are on, so it also works when the app is closed.
 */
class GridAlerts(private val context: Context) {

    private val prefs = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val _gridEnabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    private val _frequencyEnabled = MutableStateFlow(prefs.getBoolean(KEY_FREQUENCY_ENABLED, true))
    private val _inertiaEnabled = MutableStateFlow(prefs.getBoolean(KEY_INERTIA_ENABLED, false))

    /** Whether power system state alerts are on. On by default. */
    val gridEnabled: StateFlow<Boolean> = _gridEnabled.asStateFlow()

    /** Whether frequency alerts are on. On by default. */
    val frequencyEnabled: StateFlow<Boolean> = _frequencyEnabled.asStateFlow()

    /** Whether low inertia alerts are on. Off by default: low inertia is common on summer nights. */
    val inertiaEnabled: StateFlow<Boolean> = _inertiaEnabled.asStateFlow()

    val anyEnabled: Boolean get() = _gridEnabled.value || _frequencyEnabled.value || _inertiaEnabled.value

    /** True once the app has asked for the notification permission at first launch. */
    var permissionAsked: Boolean
        get() = prefs.getBoolean(KEY_PERMISSION_ASKED, false)
        set(value) { prefs.edit().putBoolean(KEY_PERMISSION_ASKED, value).apply() }

    fun setGridEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _gridEnabled.value = on
        schedule()
    }

    fun setFrequencyEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_FREQUENCY_ENABLED, on).apply()
        _frequencyEnabled.value = on
        schedule()
    }

    fun setInertiaEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_INERTIA_ENABLED, on).apply()
        _inertiaEnabled.value = on
        schedule()
    }

    /** Starts or stops the background check to match [enabled]. */
    fun schedule() {
        val work = WorkManager.getInstance(context)
        if (anyEnabled) {
            val request = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            work.cancelUniqueWork(WORK_NAME)
        }
    }

    /** True if Android lets the app post notifications (always below Android 13). */
    fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Checks [snapshot] against what the alerts saw last and notifies if needed. */
    @Synchronized
    fun onSnapshot(snapshot: Snapshot?, now: Instant = Instant.now()) {
        if (snapshot == null) return
        checkGridState(snapshot, now)
        checkFrequency(snapshot, now)
        checkInertia(snapshot, now)
    }

    private fun checkInertia(snapshot: Snapshot, now: Instant) {
        val at = parseInstant(snapshot.timestamps["kineticEnergyGws"])
        val stale = isStale(Registry.dataset("sys.kineticEnergy")!!.id, at, now)
        fun level(key: String) = prefs.getString(key, null)?.let { runCatching { InertiaLevel.valueOf(it) }.getOrNull() }
        val before = InertiaAlertState(
            notified = level(KEY_INERTIA_NOTIFIED) ?: InertiaLevel.NORMAL,
            lastAlertLevel = level(KEY_INERTIA_ALERT_LEVEL),
            lastAlertAt = prefs.getLong(KEY_INERTIA_ALERT_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            lastValueAt = prefs.getLong(KEY_INERTIA_VALUE_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
        // While inertia alerts are off, values are still followed so turning them on is quiet.
        val decision = inertiaAlert(before, snapshot.kineticEnergyGws, at, stale, now)
        if (decision.state != before) {
            prefs.edit()
                .putString(KEY_INERTIA_NOTIFIED, decision.state.notified.name)
                .putString(KEY_INERTIA_ALERT_LEVEL, decision.state.lastAlertLevel?.name)
                .putLong(KEY_INERTIA_ALERT_AT, decision.state.lastAlertAt?.toEpochMilli() ?: 0L)
                .putLong(KEY_INERTIA_VALUE_AT, decision.state.lastValueAt?.toEpochMilli() ?: 0L)
                .commit()
        }
        val alert = decision.alert ?: return
        val gws = snapshot.kineticEnergyGws ?: return
        if (_inertiaEnabled.value && canNotify()) {
            val value = String.format(java.util.Locale.getDefault(), "%,.0f", gws)
            val title = context.getString(
                if (alert == InertiaLevel.VERY_LOW) R.string.alert_inertia_very_low_title else R.string.alert_inertia_low_title,
            )
            post(
                INERTIA_NOTIFICATION_ID,
                title,
                at?.let { context.getString(R.string.alert_inertia_text_at, value, it.helsinkiClock()) }
                    ?: context.getString(R.string.alert_inertia_text, value),
            )
        }
    }

    private fun checkFrequency(snapshot: Snapshot, now: Instant) {
        val at = parseInstant(snapshot.timestamps["frequencyHz"])
        val stale = isStale(Registry.dataset("sys.frequency")!!.id, at, now)
        val before = FrequencyAlertState(
            armed = prefs.getBoolean(KEY_FREQ_ARMED, true),
            lastAlertAt = prefs.getLong(KEY_FREQ_ALERT_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            lastValueAt = prefs.getLong(KEY_FREQ_VALUE_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
        // While frequency alerts are off, values are still followed so turning them on is quiet.
        val decision = frequencyAlert(before, snapshot.frequencyHz, at, stale, now)
        if (decision.state != before) {
            prefs.edit()
                .putBoolean(KEY_FREQ_ARMED, decision.state.armed)
                .putLong(KEY_FREQ_ALERT_AT, decision.state.lastAlertAt?.toEpochMilli() ?: 0L)
                .putLong(KEY_FREQ_VALUE_AT, decision.state.lastValueAt?.toEpochMilli() ?: 0L)
                .commit()
        }
        val hz = decision.alertHz ?: return
        if (_frequencyEnabled.value && canNotify()) {
            val value = String.format(java.util.Locale.getDefault(), "%.3f", hz)
            post(
                FREQUENCY_NOTIFICATION_ID,
                context.getString(R.string.alert_frequency_title, value),
                at?.let { context.getString(R.string.alert_frequency_text_at, value, it.helsinkiClock()) }
                    ?: context.getString(R.string.alert_frequency_text, value),
            )
        }
    }

    private fun checkGridState(snapshot: Snapshot, now: Instant) {
        val since = parseInstant(snapshot.timestamps["gridState"])
        val stale = isStale(Registry.dataset("sys.gridState")!!.id, since, now)
        val remembered = prefs.getString(KEY_LAST_STATE, null)
        val decision = gridStateAlert(remembered, snapshot.gridState, stale)
        if (decision.remember != remembered) {
            prefs.edit().putString(KEY_LAST_STATE, decision.remember).commit()
        }
        val alert = decision.alert ?: return
        if (_gridEnabled.value && canNotify()) notify(alert, since)
    }

    private fun notify(alert: GridAlert, since: Instant?) {
        val time = since?.helsinkiClock()
        val (title, text) = when (alert) {
            is GridAlert.NotNormal -> {
                val state = context.getString(stateName(alert.state))
                context.getString(R.string.alert_not_normal_title, state) to
                    (time?.let { context.getString(R.string.alert_not_normal_text_since, state, it) }
                        ?: context.getString(R.string.alert_not_normal_text, state))
            }
            is GridAlert.BackToNormal -> context.getString(R.string.alert_normal_title) to
                (time?.let { context.getString(R.string.alert_normal_text_since, it) }
                    ?: context.getString(R.string.alert_normal_text))
        }
        // One state notification at a time: a newer state replaces the older one.
        post(STATE_NOTIFICATION_ID, title, text)
    }

    private fun post(id: Int, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.alert_channel_description) },
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(android.app.Notification.CATEGORY_STATUS)
            .build()
        manager.notify(id, notification)
    }

    companion object {
        private const val KEY_ENABLED = "grid_state_enabled"
        private const val KEY_LAST_STATE = "grid_state_last"
        private const val KEY_FREQUENCY_ENABLED = "frequency_enabled"
        private const val KEY_FREQ_ARMED = "frequency_armed"
        private const val KEY_FREQ_ALERT_AT = "frequency_alert_at"
        private const val KEY_FREQ_VALUE_AT = "frequency_value_at"
        private const val KEY_INERTIA_ENABLED = "inertia_enabled"
        private const val KEY_INERTIA_NOTIFIED = "inertia_notified"
        private const val KEY_INERTIA_ALERT_LEVEL = "inertia_alert_level"
        private const val KEY_INERTIA_ALERT_AT = "inertia_alert_at"
        private const val KEY_INERTIA_VALUE_AT = "inertia_value_at"
        private const val KEY_PERMISSION_ASKED = "permission_asked"
        private const val WORK_NAME = "grid-alerts"
        private const val CHANNEL_ID = "grid_state"
        private const val STATE_NOTIFICATION_ID = 209
        private const val FREQUENCY_NOTIFICATION_ID = 177
        private const val INERTIA_NOTIFICATION_ID = 260

        fun stateName(state: String): Int = when (state) {
            "normal" -> R.string.grid_normal
            "endangered" -> R.string.grid_endangered
            "disturbance" -> R.string.grid_disturbance
            "blackout" -> R.string.grid_blackout
            "restoring" -> R.string.grid_restoring
            else -> R.string.grid_unknown
        }
    }
}
