package fi.voimakiikari.app

import android.app.Application
import androidx.room.Room
import fi.voimakiikari.app.data.AppDatabase
import fi.voimakiikari.app.data.PowerRepository
import fi.voimakiikari.app.data.VoimakiikariApi
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/** Holds the app's single instances; small enough that no DI framework is needed. */
class VoimakiikariApp : Application() {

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
