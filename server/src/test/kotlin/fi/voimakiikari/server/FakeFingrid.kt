package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant

/**
 * Serves Fingrid-shaped responses for any registry dataset: one value per period
 * inside the requested window, the value being [valueOf] the dataset ID.
 */
class FakeFingrid(private val valueOf: (Int) -> Double = { it.toDouble() }) {
    data class Call(val datasetId: Int, val start: Instant, val end: Instant)

    val calls = mutableListOf<Call>()
    var failWith: HttpStatusCode? = null

    /** Datasets that Fingrid has stopped publishing: no values start after this time. */
    val publishedUntil = mutableMapOf<Int, Instant>()

    val client = HttpClient(
        MockEngine { req ->
            val id = Regex("""/datasets/(\d+)/data""").find(req.url.encodedPath)!!.groupValues[1].toInt()
            val start = Instant.parse(req.url.parameters["startTime"]!!)
            val end = Instant.parse(req.url.parameters["endTime"]!!)
            calls += Call(id, start, end)
            failWith?.let { return@MockEngine respond("", it) }
            val period = (Registry.dataset(id)?.periodMin ?: 3) * 60L
            var t = (start.epochSecond + period - 1) / period * period
            val last = minOf(end.epochSecond, publishedUntil[id]?.epochSecond ?: Long.MAX_VALUE)
            val rows = buildList {
                while (t <= last) {
                    add("""{"datasetId":$id,"startTime":"${Instant.ofEpochSecond(t)}","endTime":"${Instant.ofEpochSecond(t + period)}","value":${valueOf(id)}}""")
                    t += period
                }
            }
            respond(
                """{"data":[${rows.joinToString(",")}],"pagination":{"nextPage":null}}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        },
    )
}
