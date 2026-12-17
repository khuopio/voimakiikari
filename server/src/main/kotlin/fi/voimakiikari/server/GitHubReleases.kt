package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.coroutineContext

data class ReleaseDownloads(val tag: String, val publishedAt: Instant?, val prerelease: Boolean, val apkDownloads: Long)

/**
 * APK download counts of the GitHub releases, read from GitHub's public API once an hour
 * (no key needed: 60 calls an hour are allowed without one). Shown on the stats page.
 */
class GitHubReleases(
    private val http: HttpClient,
    private val repo: String,
    private val clock: Clock,
    private val interval: Duration = Duration.ofHours(1),
) {
    private val log = LoggerFactory.getLogger(GitHubReleases::class.java)

    @Volatile var releases: List<ReleaseDownloads> = emptyList(); private set
    @Volatile var fetchedAt: Instant? = null; private set
    @Volatile var lastError: String? = null; private set

    suspend fun run() {
        while (coroutineContext.isActive) {
            try {
                releases = fetch()
                fetchedAt = clock.instant()
                lastError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e::class.simpleName
                log.warn("GitHub releases: {}", lastError)
            }
            delay(interval.toMillis())
        }
    }

    private suspend fun fetch(): List<ReleaseDownloads> {
        val res = http.get("https://api.github.com/repos/$repo/releases?per_page=100") {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "voimakiikari-server")
        }
        if (res.status.value !in 200..299) throw IllegalStateException("GitHub answered HTTP ${res.status.value}")
        return parse(res.bodyAsText())
    }

    companion object {
        fun parse(json: String): List<ReleaseDownloads> = (Json.parseToJsonElement(json) as JsonArray).map { el ->
            val r = el.jsonObject
            val apk = r["assets"]?.jsonArray.orEmpty()
                .map { it.jsonObject }
                .filter { it["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true }
                .sumOf { it["download_count"]?.jsonPrimitive?.longOrNull ?: 0L }
            ReleaseDownloads(
                tag = r["tag_name"]?.jsonPrimitive?.content ?: "?",
                publishedAt = r["published_at"]?.jsonPrimitive?.content?.let { runCatching { Instant.parse(it) }.getOrNull() },
                prerelease = r["prerelease"]?.jsonPrimitive?.booleanOrNull ?: false,
                apkDownloads = apk,
            )
        }
    }
}
