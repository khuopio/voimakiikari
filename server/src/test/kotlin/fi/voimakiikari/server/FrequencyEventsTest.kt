package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrequencyEventsTest {
    private val t0 = Instant.parse("2026-12-05T10:00:00Z")

    private fun minutes(vararg hz: Double, start: Instant = t0) = hz.mapIndexed { i, v -> Point(start.plusSeconds(i * 60L), v) }
    private val calm = DoubleArray(20) { 50.0 }

    /** Fingrid readings of 30 and 31 December 2026, around midnight Central European time. */
    private fun realStore(): Store = tempStore().apply {
        for ((key, s) in Json.parseToJsonElement(resource("frequency-events.json")).jsonObject) {
            val t = s.jsonObject["t"]!!.jsonArray.map { Instant.ofEpochSecond(it.jsonPrimitive.long) }
            val v = s.jsonObject["v"]!!.jsonArray.map { it.jsonPrimitive.double }
            upsertSamples(Registry.dataset(key)!!.id, t.zip(v) { a, b -> Point(a, b) })
        }
    }
    private fun FrequencyEventLog.events() = json(7)["events"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
    private fun List<JsonObject>.at(start: String) = single { it.str("start") == start }

    @Test
    fun shortDipIsOneSuddenEvent() {
        val e = FrequencyDetector.detect(minutes(*calm, 49.88, 49.95, 50.0)).single()
        assertEquals(1, e.readingsOutside)
        assertTrue(e.sudden)
        assertFalse(e.over)
        assertEquals(50.0, e.from.value)
        assertEquals(49.88, e.to.value)
    }

    @Test
    fun jumpInsideTheBandIsAnEventAndSmallMovesAreNot() {
        assertEquals(emptyList(), FrequencyDetector.detect(minutes(*calm, 50.07, 50.0, 49.93)))
        val e = FrequencyDetector.detect(minutes(*calm, 50.08, 50.06)).single()
        assertEquals(0, e.readingsOutside)
        assertTrue(e.over)
    }

    @Test
    fun aGapInTheReadingsIsNotAJump() {
        val before = minutes(*calm)
        val after = minutes(50.09, 50.09, start = before.last().start.plusSeconds(600))
        assertEquals(emptyList(), FrequencyDetector.detect(before + after))
    }

    @Test
    fun slowDriftIsMeasuredFromTheLastNearNormalReading() {
        val e = FrequencyDetector.detect(minutes(*calm, 50.03, 50.06, 50.08, 50.1, 50.11, 50.12, 50.11, 50.09)).single()
        assertFalse(e.sudden)
        assertEquals(50.03, e.from.value)
        assertEquals(50.12, e.to.value)
        assertEquals(3, e.readingsOutside)
        assertNull(marketBoundary(e))
    }

    @Test
    fun excursionsTenMinutesApartAreOneEvent() {
        val f = minutes(*calm, 50.11, *DoubleArray(9) { 50.05 }, 50.11, *DoubleArray(10) { 50.05 }, 50.11)
        assertEquals(listOf(2, 1), FrequencyDetector.detect(f).map { it.readingsOutside })
    }

    @Test
    fun theNightOf31DecemberCameFromOutsideFinland() {
        val log = FrequencyEventLog(realStore(), MutableClock(Instant.parse("2026-12-31T10:00:00Z")))
        log.scan()
        val e = log.events().at("2026-12-30T22:59:51Z")
        assertEquals("over", e.str("direction"))
        assertEquals(50.147, e["extremeHz"]!!.jsonPrimitive.double)
        assertEquals("elsewhere", e.str("cause"))
        assertEquals("day", e.str("marketBoundary"))
        assertEquals(732, e["neededMw"]!!.jsonPrimitive.int)
        assertTrue(e["finlandMw"]!!.jsonPrimitive.int in 0..100)
        assertEquals("true", e.str("settled"))
        assertEquals(JsonNull, e["nordic"])
    }

    @Test
    fun aRiseInFinnishConsumptionExplainsPartOfTheDipOf30December() {
        val log = FrequencyEventLog(realStore(), MutableClock(Instant.parse("2026-12-31T10:00:00Z")))
        log.scan()
        val e = log.events().at("2026-12-29T23:29:51Z")
        assertEquals("under", e.str("direction"))
        assertEquals("partly", e.str("cause"))
        assertEquals("quarter", e.str("marketBoundary"))
        assertTrue(e["finlandMw"]!!.jsonPrimitive.int in 200..300)
    }

    @Test
    fun theLogOutlivesTheReadingsAndIsNotRewritten() {
        val store = realStore()
        val clock = MutableClock(Instant.parse("2026-12-31T10:00:00Z"))
        FrequencyEventLog(store, clock).scan()
        clock.advance(Duration.ofDays(30))
        store.maintain(clock.now)
        val log = FrequencyEventLog(store, clock)
        log.scan()
        assertEquals("elsewhere", log.json(60)["events"]!!.jsonArray.map { it.jsonObject }.at("2026-12-30T22:59:51Z").str("cause"))
    }

    @Test
    fun aFreshEventIsUnknownUntilItsDataArrives() {
        val store = tempStore()
        val clock = MutableClock(t0.plusSeconds(21 * 60))
        store.upsertSamples(177, minutes(*calm, 49.88))
        val log = FrequencyEventLog(store, clock)
        log.scan()
        assertEquals("unknown", log.events().single().str("cause"))
        assertEquals("false", log.events().single().str("settled"))

        // Consumption jumps by 800 MW with the dip, so Finland explains it.
        val times = (0..10).map { t0.plusSeconds(it * 180L) }
        val dip = t0.plusSeconds(20 * 60)
        store.upsertSamples(192, times.map { Point(it, 9000.0) })
        store.upsertSamples(180, times.map { Point(it, 500.0) })
        store.upsertSamples(193, times.map { Point(it, if (it < dip) 9000.0 else 9800.0) })
        clock.advance(Duration.ofMinutes(40))
        log.scan()
        val e = log.events().single()
        assertEquals("finland", e.str("cause"))
        assertEquals(800, e["finlandMw"]!!.jsonPrimitive.int)
        assertEquals("true", e.str("settled"))
    }

    private fun outage(id: String, start: Instant, mw: Double, planned: Boolean = false) = Outage(
        id, 1, "A80", null, "Unit $id", null, "B14", mw, if (planned) "A53" else "A54", start, start.plusSeconds(86_400),
        listOf(AvailablePeriod(start, start.plusSeconds(86_400), 0.0)), null, null, null,
    )

    @Test
    fun nordicSearchKeepsUnplannedOutagesThatBeganThen() = runTest {
        val e = FrequencyDetector.detect(minutes(*calm, 49.85)).single()
        val at = e.start
        val link = TransmissionOutage("L", 1, null, "a", "b", listOf("NordLink"), "B22", "A54", at, at.plusSeconds(3600), emptyList(), null, null)
        val search = NordicOutageSearch(
            production = { area, _, _ ->
                when (area) {
                    NordicOutageSearch.ZONES["SE3"] -> listOf(
                        outage("hit", at.minusSeconds(120), 1100.0), outage("planned", at, 900.0, planned = true),
                        outage("earlier", at.minusSeconds(7200), 900.0), outage("small", at, 50.0),
                    )
                    NordicOutageSearch.ZONES["NO1"] -> error("HTTP 503")
                    else -> emptyList()
                }
            },
            // Reported once for each direction.
            link = { inArea, outArea, _, _ -> if (NordicOutageSearch.LINKS["NO2–DE"]!!.toList().containsAll(listOf(inArea, outArea))) listOf(link.copy(id = inArea)) else emptyList() },
        )
        val found = search.find(e)
        assertEquals(listOf("Unit hit", "NordLink"), found.outages.map { it.name })
        assertEquals(1, found.failed)
        assertEquals("NO1: HTTP 503", found.lastError)

        // Losing production can't push frequency up, so only links are asked about.
        val up = search.find(FrequencyDetector.detect(minutes(*calm, 50.15)).single())
        assertEquals(listOf("NordLink"), up.outages.map { it.name })
        assertEquals(NordicOutageSearch.LINKS.size * 2, up.queries)
    }

    @Test
    fun aFailedQueryIsMadeOnceMore() = runTest {
        val e = FrequencyDetector.detect(minutes(*calm, 49.85)).single()
        var tries = 0
        val search = NordicOutageSearch(
            production = { area, _, _ ->
                if (area != NordicOutageSearch.ZONES["NO1"]) emptyList()
                else if (tries++ == 0) error("HTTP 599") else listOf(outage("late", e.start, 700.0))
            },
            link = { _, _, _, _ -> emptyList() },
        )
        val found = search.find(e)
        assertEquals(listOf("Unit late"), found.outages.map { it.name })
        assertEquals(0, found.failed)
        assertNull(found.lastError)
    }

    @Test
    fun nordicChecksFollowTheScheduleAndSurviveFailures() = runTest {
        val store = tempStore()
        val clock = MutableClock(t0.plusSeconds(20 * 60))
        store.upsertSamples(177, minutes(*calm, 49.88))
        var asked = 0
        var fail = true
        val log = FrequencyEventLog(store, clock, nordic = { asked++; NordicFindings(emptyList(), 2, if (fail) 2 else 0, "x".takeIf { fail }) })
        suspend fun after(d: Duration): Int { clock.advance(d); log.scan(); log.checkNordic(); return asked }

        assertEquals(0, after(Duration.ofMinutes(5)))
        assertEquals(1, after(Duration.ofHours(4)))
        assertEquals(1, after(Duration.ofMinutes(5)))
        assertEquals(JsonNull, log.events().single()["nordic"])
        fail = false
        assertEquals(2, after(Duration.ofMinutes(15)))
        assertEquals(0, log.events().single()["nordic"]!!.jsonObject["outages"]!!.jsonArray.size)
        assertEquals(2, after(Duration.ofMinutes(5)))
        assertEquals(3, after(Duration.ofHours(6)))
        assertEquals(4, after(Duration.ofHours(24)))
        assertEquals(4, after(Duration.ofHours(24)))
    }

    @Test
    fun eventsEndpoint() = testApplication {
        val clock = MutableClock(Instant.parse("2026-12-31T10:00:00Z"))
        val store = realStore()
        val log = FrequencyEventLog(store, clock).apply { scan() }
        application { module(ServerState(store, clock, null, null, "none", events = log)) }
        val one = Json.parseToJsonElement(client.get("/events?days=1").bodyAsText()).jsonObject["events"]!!.jsonArray
        assertEquals(listOf("2026-12-30T22:59:51Z"), one.map { it.jsonObject.str("start") })
    }
}
