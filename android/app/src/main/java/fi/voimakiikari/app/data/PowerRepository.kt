package fi.voimakiikari.app.data

import fi.voimakiikari.app.domain.isMaintenanceResponse
import fi.voimakiikari.registry.Registry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import retrofit2.HttpException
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
    private val _maintenance = MutableStateFlow(false)

    /**
     * True while the last request got the server's "being updated" answer, until the next
     * request gets through (or fails some other way).
     */
    val maintenance: StateFlow<Boolean> = _maintenance.asStateFlow()

    val snapshot: Flow<Cached<Snapshot>?> = observe(SNAPSHOT_KEY) { json.decodeFromString<Snapshot>(it) }

    fun borderHistory(range: HistoryRange): Flow<Cached<History>?> = history(BORDER_KEYS, range)

    /** Cached `/history` for [keys] (registry keys) over [range]. */
    fun history(keys: List<String>, range: HistoryRange): Flow<Cached<History>?> =
        observe(historyKey(keys, range)) { json.decodeFromString<History>(it) }

    suspend fun refreshSnapshot(): Result<Unit> = fetch(SNAPSHOT_KEY) {
        api.snapshot().use { body -> body.string() }.also { validate<Snapshot>(it) }
    }

    suspend fun refreshBorderHistory(range: HistoryRange): Result<Unit> = refreshHistory(BORDER_KEYS, range)

    suspend fun refreshHistory(keys: List<String>, range: HistoryRange): Result<Unit> =
        fetch(historyKey(keys, range)) {
            api.history(keys.joinToString(","), range.param).use { body -> body.string() }
                .also { validate<History>(it) }
        }

    /** Cached `/outages` for the next [OUTAGE_DAYS] days. */
    val outages: Flow<Cached<OutageList>?> = observe(OUTAGES_KEY) { json.decodeFromString<OutageList>(it) }

    suspend fun refreshOutages(): Result<Unit> = fetch(OUTAGES_KEY) {
        api.outages(OUTAGE_DAYS).use { body -> body.string() }.also { validate<OutageList>(it) }
    }

    /** Throws if [body] is not a valid [T], so a broken response never replaces the cache. */
    private inline fun <reified T> validate(body: String) {
        json.decodeFromString<T>(body)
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
                _maintenance.value = false
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _maintenance.value = e is HttpException &&
                    isMaintenanceResponse(e.code(), runCatching { e.response()?.errorBody()?.string() }.getOrNull())
                Result.failure(e)
            }
        }

    companion object {
        private const val SNAPSHOT_KEY = "snapshot"
        const val OUTAGE_DAYS = 7
        private const val OUTAGES_KEY = "outages.$OUTAGE_DAYS"
        private fun historyKey(keys: List<String>, range: HistoryRange) =
            "history.${keys.joinToString(",")}.${range.param}"

        /** Registry keys of the border flows the app shows, as `/history` expects them. */
        val BORDER_KEYS: List<String> = Registry.borders.map { "flow.${it.code}" }
    }
}
