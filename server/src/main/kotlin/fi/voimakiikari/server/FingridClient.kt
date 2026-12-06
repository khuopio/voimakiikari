package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

class RateLimitedException(val retryAfter: Duration?) : Exception("Fingrid answered 429 Too Many Requests")

class FingridHttpException(val status: Int, message: String) : Exception(message)

/** Fingrid answers 403 once the key's daily quota is spent (or the key is wrong). */
class QuotaExceededException(message: String) : Exception(message)

/**
 * Reads time series from Fingrid's open data API
 * (`GET {base}/datasets/{id}/data`, key in the `x-api-key` header).
 * Every request, including each further page, goes through the [RateLimiter],
 * which spaces calls from the end of the previous response.
 */
class FingridClient(
    private val http: HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val limiter: RateLimiter,
    private val pageSize: Int = 20_000,
    private val maxPages: Int = 5,
) {
    suspend fun fetch(datasetId: Int, start: Instant, end: Instant): List<Point> {
        val points = mutableListOf<Point>()
        var page = 1
        while (page <= maxPages) {
            limiter.acquire()
            val parsed = try {
                val response = http.get("${baseUrl.trimEnd('/')}/datasets/$datasetId/data") {
                    header("x-api-key", apiKey)
                    parameter("startTime", format(start))
                    parameter("endTime", format(end))
                    parameter("format", "json")
                    parameter("pageSize", pageSize)
                    parameter("page", page)
                    parameter("sortBy", "startTime")
                    parameter("sortOrder", "asc")
                }
                checkStatus(response, datasetId)
                parse(response.bodyAsText())
            } finally {
                limiter.finished()
            }
            points += parsed.points
            val next = parsed.nextPage
            if (next == null || next <= page || parsed.points.isEmpty()) break
            page = next
        }
        return points
    }

    private suspend fun checkStatus(response: HttpResponse, datasetId: Int) {
        when {
            response.status == HttpStatusCode.TooManyRequests -> {
                val retry = response.headers["Retry-After"]?.trim()?.toLongOrNull()?.let { Duration.ofSeconds(it) }
                throw RateLimitedException(retry)
            }
            response.status == HttpStatusCode.Forbidden -> {
                val excerpt = response.bodyAsText().take(200)
                throw QuotaExceededException("Fingrid dataset $datasetId: HTTP 403 $excerpt")
            }
            response.status.value !in 200..299 -> {
                // The body may echo request details; keep only a short excerpt and never the key.
                val excerpt = response.bodyAsText().take(200)
                throw FingridHttpException(response.status.value, "Fingrid dataset $datasetId: HTTP ${response.status.value} $excerpt")
            }
        }
    }

    data class Parsed(val points: List<Point>, val nextPage: Int?)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun format(t: Instant): String = t.truncatedTo(ChronoUnit.SECONDS).toString()

        fun parseTime(s: String): Instant =
            runCatching { Instant.parse(s) }.getOrElse { OffsetDateTime.parse(s).toInstant() }

        /**
         * Accepts `{"data": [...], "pagination": {...}}` and, leniently, a bare array.
         * Rows look like `{"datasetId": 87, "startTime": "...Z", "endTime": "...Z", "value": 123.4}`.
         * Rows without a numeric value are skipped.
         */
        fun parse(body: String): Parsed {
            val root = json.parseToJsonElement(body)
            val rows: JsonArray = when (root) {
                is JsonArray -> root
                is JsonObject -> root["data"]?.jsonArray ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            val points = rows.mapNotNull { row ->
                val obj = row as? JsonObject ?: return@mapNotNull null
                val start = obj.string("startTime") ?: obj.string("start_time") ?: return@mapNotNull null
                val value = (obj["value"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                Point(parseTime(start), value)
            }
            val nextPage = ((root as? JsonObject)?.get("pagination") as? JsonObject)
                ?.get("nextPage")?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull }
            return Parsed(points, nextPage)
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

