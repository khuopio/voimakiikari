package fi.voimakiikari.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NordicSchedulesTest {
    private val at = Instant.parse("2026-12-30T23:00:00Z")
    private val germany = NordicScheduleSearch.LINKS.getValue("NO2–DE")
    private val poland = NordicScheduleSearch.LINKS.getValue("SE4–PL")

    private fun steps(vararg s: Pair<Long, Double>, minutes: Long = 15) = s.map { (offset, mw) ->
        val start = at.plus(Duration.ofMinutes(offset))
        MarketStep(start, start.plus(Duration.ofMinutes(minutes)), mw)
    }

    @Test
    fun parsesRepeatedQuartersAndAsksForTotalSchedules() = runTest {
        val urls = mutableListOf<String>()
        val engine = MockEngine { urls += it.url.toString(); respond(resource("entsoe-a09-schedule.xml")) }
        val got = EntsoeScheduleClient(HttpClient(engine), "https://x/api", "tok").fetch("in", "out", at, at.plusSeconds(3600))
        assertEquals(8, got.size)
        assertEquals(listOf(1400.0, 600.0), got.filter { it.start == at.minusSeconds(900) || it.start == at }.map { it.value })
        assertTrue("documentType=A09" in urls.single() && "contract_MarketAgreement.Type=A05" in urls.single())
    }

    @Test
    fun noDataIsEmptyButAnErrorIsAnError() = runTest {
        fun client(body: String, status: Int) = EntsoeScheduleClient(HttpClient(MockEngine { respond(body, HttpStatusCode.fromValue(status)) }), "https://x/api", "tok")
        assertEquals(emptyList(), client("<Acknowledgement_MarketDocument>No matching data found</Acknowledgement_MarketDocument>", 400).fetch("a", "b", at, at))
        assertFailsWith<IllegalStateException> { client("busy", 503).fetch("a", "b", at, at) }
    }

    @Test
    fun sumsTheLinksAndRanksTheChange() = runTest {
        val found = NordicScheduleSearch({ inArea, outArea, _, _ ->
            when (outArea to inArea) {
                // Export falls by 800 MW at the event, and by 600 MW a quarter later.
                germany -> steps(-30L to 1400.0, -15L to 1400.0, 0L to 600.0, 15L to 0.0)
                // Turns from 100 MW import to 100 MW export at the event; hourly values.
                poland -> steps(0L to 100.0, minutes = 60)
                poland.second to poland.first -> steps(-60L to 100.0, minutes = 60)
                else -> emptyList()
            }
        }).find(at)
        assertEquals(mapOf("NO2–DE" to -800.0, "SE4–PL" to 200.0), found.links.associate { it.name to it.change })
        assertEquals(-600.0, found.netChangeMw)
        // Quarters with both links: −15 min (0), 0 (−600) and 15 min (−600, the same size).
        assertEquals(1, found.rank)
        assertEquals(3, found.of)
        assertEquals(NordicScheduleSearch.LINKS.size - 2, found.missing.size)
    }

    @Test
    fun aLinkWithAFailedDirectionIsLeftOut() = runTest {
        val found = NordicScheduleSearch({ inArea, outArea, _, _ ->
            when (outArea to inArea) {
                germany -> steps(-15L to 1400.0, 0L to 600.0)
                germany.second to germany.first -> error("HTTP 599")
                else -> emptyList()
            }
        }).find(at)
        assertEquals(emptyList(), found.links)
        assertNull(found.netChangeMw)
        assertNull(found.rank)
        assertEquals(1, found.failed)
    }

    private fun calmThen(hz: Double, start: Instant) = List(20) { Point(start.plusSeconds(it * 60L), 50.0) } + Point(start.plusSeconds(1200), hz)

    @Test
    fun theLogAsksOnlyAboutMarketPeriodChanges() = runTest {
        val store = tempStore()
        val clock = MutableClock(at.plus(Duration.ofHours(6)))
        store.upsertSamples(177, calmThen(50.15, at.minusSeconds(1209)) + calmThen(49.85, at.plusSeconds(3600 * 1 + 7 * 60 - 1200)))
        val asked = mutableListOf<Instant>()
        val log = FrequencyEventLog(store, clock, schedules = { t ->
            asked += t
            ScheduleFindings(t, listOf(LinkSchedule("NO2–DE", 1400.0, 600.0)), emptyList(), 1, 95, 22, 0, null)
        })
        log.scan()
        repeat(4) { log.checkSchedules() }
        assertEquals(listOf(at), asked)
        val (late, onTime) = log.json(7)["events"]!!.jsonArray.map { it.jsonObject }
        assertEquals(JsonNull, late["schedule"])
        assertEquals(-800, onTime["schedule"]!!.jsonObject["netChangeMw"]!!.jsonPrimitive.int)
        clock.advance(Duration.ofHours(24))
        repeat(4) { log.checkSchedules() }
        assertEquals(listOf(at, at), asked)
    }

    @Test
    fun aTableFromTheFirstVersionGetsTheNewColumns() {
        val store = tempStore()
        store.withConnection { c ->
            c.createStatement().use {
                it.execute("CREATE TABLE frequency_events(start_utc INTEGER PRIMARY KEY, end_utc INTEGER NOT NULL, settled INTEGER NOT NULL, body TEXT NOT NULL, nordic TEXT, nordic_checks INTEGER NOT NULL DEFAULT 0)")
                it.execute("INSERT INTO frequency_events VALUES(${at.epochSecond}, ${at.epochSecond}, 1, '{}', NULL, 3)")
            }
        }
        repeat(2) { assertEquals(0, EventStore(store).since(at).single().scheduleChecks) }
    }
}
