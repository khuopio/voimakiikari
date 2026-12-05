package fi.voimakiikari.app.data

import fi.voimakiikari.registry.Registry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Instant

/** A parsed server response and when the app fetched it. */
data class Cached<T>(val value: T, val fetchedAt: Instant)

/**
 * Single source of truth for the screens: data flows from the server into Room, and
 * from Room to the ViewModels. A failed refresh leaves the cached copy in place.
 */
class PowerRepository(
    private val api: VoimakiikariApi,
    private val dao: CacheDao,
    private val json: Json = AppJson,
    private val clock: Clock = Clock.systemUTC(),
) {
    val snapshot: Flow<Cached<Snapshot>?> = observe(SNAPSHOT_KEY) { json.decodeFromString<Snapshot>(it) }

    fun borderHistory(range: HistoryRange): Flow<Cached<History>?> =
        observe(historyKey(range)) { json.decodeFromString<History>(it) }

    suspend fun refreshSnapshot(): Result<Unit> = fetch(SNAPSHOT_KEY) {
        api.snapshot().use { body -> body.string() }.also { json.decodeFromString<Snapshot>(it) }
    }

    suspend fun refreshBorderHistory(range: HistoryRange): Result<Unit> = fetch(historyKey(range)) {
        api.history(BORDER_SERIES, range.param).use { body -> body.string() }
            .also { json.decodeFromString<History>(it) }
    }

    private fun <T> observe(key: String, parse: (String) -> T): Flow<Cached<T>?> =
        dao.observe(key).map { row ->
            row?.let { r ->
                runCatching { Cached(parse(r.json), Instant.ofEpochMilli(r.fetchedAtMs)) }.getOrNull()
            }
        }

    /** Downloads and validates a response, then stores it. Never throws except on cancellation. */
    private suspend fun fetch(key: String, download: suspend () -> String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val body = download()
                dao.put(CachedResponse(key, body, clock.millis()))
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    companion object {
        private const val SNAPSHOT_KEY = "snapshot"
        private fun historyKey(range: HistoryRange) = "history.borders.${range.param}"

        /** Registry keys of the six border flows, as `/history` expects them. */
        val BORDER_SERIES: String = Registry.borders.joinToString(",") { "flow.${it.code}" }
    }
}
