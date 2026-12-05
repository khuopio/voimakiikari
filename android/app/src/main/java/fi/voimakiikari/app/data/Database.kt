package fi.voimakiikari.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The last good server response per request (the snapshot, and history per range), so the
 * app can show data and its age while offline.
 */
@Entity(tableName = "cached_response")
data class CachedResponse(
    @PrimaryKey @ColumnInfo(name = "cache_key") val key: String,
    val json: String,
    @ColumnInfo(name = "fetched_at_ms") val fetchedAtMs: Long,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_response WHERE cache_key = :key")
    fun observe(key: String): Flow<CachedResponse?>

    @Upsert
    suspend fun put(response: CachedResponse)
}

@Database(entities = [CachedResponse::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cache(): CacheDao
}
