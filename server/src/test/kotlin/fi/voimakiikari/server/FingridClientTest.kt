package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FingridClientTest {
    private val clock = MutableClock(Instant.parse("2026-12-05T10:10:00Z"))
    private val limiter = RateLimiter(Duration.ofSeconds(2), 100, clock) { clock.advance(it) }
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun followsPagesSendsKeyAndCountsEveryPage() = runTest {
        val requests = mutableListOf<io.ktor.client.request.HttpRequestData>()
        val engine = MockEngine { req ->
            requests += req
            when (req.url.parameters["page"]) {
                "1" -> respond(resource("fingrid-87-page1.json"), HttpStatusCode.OK, json)
                else -> respond(resource("fingrid-87-page2.json"), HttpStatusCode.OK, json)
            }
        }
        val client = FingridClient(HttpClient(engine), "https://data.fingrid.fi/api", "secret", limiter)

        val points = client.fetch(87, Instant.parse("2026-12-05T10:00:00Z"), Instant.parse("2026-12-05T10:10:00Z"))

        assertEquals(listOf(-812.4, -799.1, -805.0), points.map { it.value })
        assertEquals(Instant.parse("2026-12-05T10:06:00Z"), points.last().start)
        assertEquals(2, requests.size)
        val first = requests.first()
        assertEquals("/api/datasets/87/data", first.url.encodedPath)
        assertEquals("secret", first.headers["x-api-key"])
        assertEquals("2026-12-05T10:00:00Z", first.url.parameters["startTime"])
        assertEquals("startTime", first.url.parameters["sortBy"])
        assertTrue(requests.none { it.url.toString().contains("secret") }, "key must not be in the URL")
        assertEquals(2, limiter.callsInLast24h())
    }

    @Test
    fun turns429IntoRateLimitedWithRetryAfter() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "7")) }
        val client = FingridClient(HttpClient(engine), "https://x/api", "k", limiter)
        val e = assertFailsWith<RateLimitedException> { client.fetch(87, clock.now, clock.now) }
        assertEquals(Duration.ofSeconds(7), e.retryAfter)
    }

    @Test
    fun parsesBareArraysAndSkipsNullValues() {
        val parsed = FingridClient.parse(
            """[{"startTime":"2026-12-05T10:00:00+00:00","value":1.5},{"startTime":"2026-12-05T10:03:00Z","value":null}]""",
        )
        assertEquals(listOf(Point(Instant.parse("2026-12-05T10:00:00Z"), 1.5)), parsed.points)
        assertEquals(null, parsed.nextPage)
    }
}
