package fi.voimakiikari.app

import android.app.Application
import androidx.room.Room
import fi.voimakiikari.app.alerts.GridAlerts
import fi.voimakiikari.app.data.AppDatabase
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.data.VoimakiikariApi
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Holds the app's single instances; small enough that no DI framework is needed. */
class VoimakiikariApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val gridAlerts: GridAlerts by lazy { GridAlerts(this) }

    val settings: AppSettings by lazy { AppSettings(this) }

    override fun onCreate() {
        super.onCreate()
        gridAlerts.schedule()
        // Every snapshot the app fetches while open is checked too, not only the background ones.
        appScope.launch { repository.snapshot.collect { gridAlerts.onSnapshot(it?.value) } }
    }

    val repository: PowerRepository by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val api = Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL)
            .client(client)
            .build()
            .create(VoimakiikariApi::class.java)
        val db = Room.databaseBuilder(this, AppDatabase::class.java, "voimakiikari.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
        PowerRepository(api, db.cache())
    }
}
