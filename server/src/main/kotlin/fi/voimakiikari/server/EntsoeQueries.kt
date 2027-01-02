package fi.voimakiikari.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Duration

/** One call and what to do with its answer, so that a failed one can be made again. */
internal class EntsoeQuery(val name: String, val run: suspend () -> Unit)

/** [failed] are the calls that failed both times. */
internal class QueryResult(val failed: List<EntsoeQuery>, val lastError: String?)

/** Runs [queries] one at a time. ENTSO-E times out now and then, so what failed is asked once more at the end. */
internal suspend fun runQueries(queries: List<EntsoeQuery>, spacing: Duration): QueryResult {
    var lastError: String? = null
    suspend fun failing(ask: List<EntsoeQuery>): List<EntsoeQuery> = ask.filter { q ->
        delay(spacing.toMillis())
        try {
            q.run()
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = "${q.name}: ${e.message ?: e::class.simpleName}"
            true
        }
    }
    val failed = failing(failing(queries))
    return QueryResult(failed, lastError.takeIf { failed.isNotEmpty() })
}
