package fi.voimakiikari.app.alerts

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import fi.voimakiikari.app.VoimakiikariApp
import kotlinx.coroutines.flow.first

/** The 15-minute background check: fetch `/snapshot`, then let [GridAlerts] compare it. */
class AlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as VoimakiikariApp
        if (!app.gridAlerts.anyEnabled) return Result.success()
        // A failed fetch leaves the cached snapshot, which then is stale and alerts nothing.
        app.repository.refreshSnapshot()
        app.gridAlerts.onSnapshot(app.repository.snapshot.first()?.value)
        return Result.success()
    }
}
