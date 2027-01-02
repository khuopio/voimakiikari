package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One stretch of frequency readings outside 49.9–50.1 Hz, or a jump between two readings.
 * [from] and [to] are the readings around the change that is explained: the biggest single
 * step when it was sudden, else from the last near-normal reading to the extreme.
 */
data class FrequencyEvent(
    val start: Instant,
    val end: Instant,
    /** Readings outside the band; Fingrid gives one a minute. 0 for a jump that stayed inside. */
    val readingsOutside: Int,
    val extreme: Point,
    val from: Point,
    val to: Point,
    val sudden: Boolean,
) {
    val over: Boolean get() = to.value > from.value
    val changeHz: Double get() = to.value - from.value
}

/** Finds events in one-minute frequency readings. */
object FrequencyDetector {
    const val LOW_HZ = 49.9
    const val HIGH_HZ = 50.1
    /** A change this big between two consecutive readings is an event even inside the band. */
    const val JUMP_HZ = 0.08
    /** A step this big, in the event's direction, is taken as the moment it happened. */
    const val SUDDEN_HZ = 0.05
    private const val NEAR_NORMAL_HZ = 0.05
    private const val MAX_STEP_S = 120L
    /** Flagged readings at most this far apart belong to the same event. */
    const val MERGE_S = 600L
    /** How far before the event its beginning is looked for. */
    const val LOOK_BACK_S = 900L

    fun outside(hz: Double) = hz < LOW_HZ || hz > HIGH_HZ

    /** Events in [f], oldest first. One that starts within [LOOK_BACK_S] of the first reading is left out: its beginning is not known. */
    fun detect(f: List<Point>): List<FrequencyEvent> {
        fun s(i: Int) = f[i].start.epochSecond
        fun step(i: Int) = if (i > 0 && s(i) - s(i - 1) <= MAX_STEP_S) f[i].value - f[i - 1].value else 0.0

        val groups = mutableListOf<MutableList<Int>>()
        for (i in f.indices) {
            // The small margin keeps a step of exactly the limit from falling to rounding.
            if (!outside(f[i].value) && abs(step(i)) < JUMP_HZ - 1e-9) continue
            val last = groups.lastOrNull()
            if (last != null && s(i) - s(last.last()) <= MERGE_S) last += i else groups += mutableListOf(i)
        }
        return groups.filter { s(it.first()) - s(0) >= LOOK_BACK_S }.map { g ->
            val first = g.first()
            val outside = g.count { outside(f[it].value) }
            val extreme = if (outside > 0) g.maxBy { abs(f[it].value - 50) } else g.maxBy { abs(step(it)) }
            val sign = if (outside > 0) (if (f[extreme].value > 50) 1 else -1) else (if (step(extreme) > 0) 1 else -1)
            val searchFrom = (0..first).first { s(first) - s(it) <= 300 }
            val biggest = (searchFrom..extreme).maxBy { sign * step(it) }
            val sudden = sign * step(biggest) >= SUDDEN_HZ
            val from = if (sudden) biggest - 1 else {
                val before = (0 until first).filter { s(first) - s(it) <= LOOK_BACK_S }
                before.lastOrNull { abs(f[it].value - 50) <= NEAR_NORMAL_HZ } ?: before.firstOrNull() ?: first
            }
            FrequencyEvent(
                start = f[first].start, end = f[g.last()].start, readingsOutside = outside, extreme = f[extreme],
                from = f[from], to = f[if (sudden) biggest else extreme], sudden = sudden,
            )
        }
    }
}

enum class Cause { FINLAND, PARTLY, ELSEWHERE, UNKNOWN }

/** How one measured series changed over an event. */
data class SeriesChange(val key: String, val before: Double, val after: Double) {
    val change: Double get() = after - before
}

/**
 * What changed in Finland over an event.
 *
 * Finland is part of the Nordic synchronous area, so a deviation is caused by an imbalance
 * anywhere in it. Finland's own part is the change in what it feeds into the Nordic grid:
 * production − consumption − export to Estonia (the only link out of the area from here).
 * It is compared with the power it takes to move the Nordic frequency that much.
 */
data class FinlandChange(val changes: List<SeriesChange>, val event: FrequencyEvent) {
    private fun change(key: String) = changes.firstOrNull { it.key == key }?.change

    /** Change of Finland's feed to the Nordic grid in MW, positive when it pushed frequency the way it went. */
    val contributionMw: Double? = run {
        val production = change("sys.production") ?: return@run null
        val consumption = change("sys.consumption") ?: return@run null
        val estonia = change("flow.EE") ?: return@run null
        (production - consumption - estonia) * if (event.over) 1 else -1
    }

    val neededMw: Double = abs(event.changeHz) * NORDIC_MW_PER_HZ

    val cause: Cause = when {
        contributionMw == null || neededMw <= 0 -> Cause.UNKNOWN
        contributionMw >= neededMw * 0.5 -> Cause.FINLAND
        contributionMw >= neededMw * 0.2 -> Cause.PARTLY
        else -> Cause.ELSEWHERE
    }

    companion object {
        /**
         * The regulating strength FCR-N alone gives: 600 MW over 0.1 Hz. Loads and FCR-D add to it, so
         * the true imbalance is at least about this big and Finland's share, if anything, smaller.
         */
        const val NORDIC_MW_PER_HZ = 6_000.0

        val KEYS: List<String> =
            listOf("sys.production", "sys.consumption") +
                Registry.productionTypes.filter { !it.isForecast }.mapNotNull { Registry.dataset(it.datasetId)?.key } +
                listOf("flow.EE", "flow.SE1", "flow.SE3", "flow.NO", "sys.boilers", "sys.battery", "sys.batteryDischarge")

        private val SEARCH: Duration = Duration.ofMinutes(10)

        /** Averages of the two values just before and just after the change; null until the values after it have come. */
        fun of(event: FrequencyEvent, store: Store): FinlandChange? {
            val changes = KEYS.mapNotNull { key ->
                val ds = Registry.dataset(key) ?: return@mapNotNull null
                val before = store.samples(ds.id, event.from.start.minus(SEARCH), event.from.start).takeLast(2)
                val after = store.samples(ds.id, event.to.start, event.to.start.plus(SEARCH)).take(2)
                if (before.size < 2 || after.size < 2) return@mapNotNull null
                SeriesChange(key, signed(ds.id, before.map { it.value }.average()), signed(ds.id, after.map { it.value }.average()))
            }
            return FinlandChange(changes, event).takeIf { it.contributionMw != null }
        }
    }
}

/**
 * The market period change an event falls on, if any: `day`, `hour` or `quarter`. Trade in Europe
 * runs in quarter hours, and cross-border schedules change at their edges, most of all when the
 * market day changes at midnight Central European time.
 */
fun marketBoundary(event: FrequencyEvent): String? {
    val t = boundaryTime(event)?.atZone(MARKET_ZONE) ?: return null
    return if (t.minute != 0) "quarter" else if (t.hour != 0) "hour" else "day"
}

/** The start of the market period whose change a sudden event falls on. */
fun boundaryTime(event: FrequencyEvent): Instant? {
    if (!event.sudden) return null
    val s = event.to.start.epochSecond
    val nearest = Math.floorDiv(s + 450, 900L) * 900
    return Instant.ofEpochSecond(nearest).takeIf { abs(s - nearest) <= 90 }
}

private val MARKET_ZONE = ZoneId.of("Europe/Brussels")

/** The saved events, one row each, as the JSON that `/events` serves. */
class EventStore(private val store: Store) {
    data class Row(val start: Instant, val end: Instant, val settled: Boolean, val body: String, val nordic: String?, val nordicChecks: Int,
        val schedule: String?, val scheduleChecks: Int)

    init {
        store.withConnection { c ->
            c.createStatement().use {
                it.execute(
                    """CREATE TABLE IF NOT EXISTS frequency_events(
                        start_utc INTEGER PRIMARY KEY, end_utc INTEGER NOT NULL, settled INTEGER NOT NULL,
                        body TEXT NOT NULL, nordic TEXT, nordic_checks INTEGER NOT NULL DEFAULT 0)""",
                )
                // Added after the table was first deployed.
                val columns = it.executeQuery("PRAGMA table_info(frequency_events)").use { rs -> buildSet { while (rs.next()) add(rs.getString("name")) } }
                if ("schedule" !in columns) it.execute("ALTER TABLE frequency_events ADD COLUMN schedule TEXT")
                if ("schedule_checks" !in columns) it.execute("ALTER TABLE frequency_events ADD COLUMN schedule_checks INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    /** Events that began at or after [from], newest first. */
    fun since(from: Instant): List<Row> = store.withConnection { c ->
        c.prepareStatement("SELECT start_utc, end_utc, settled, body, nordic, nordic_checks, schedule, schedule_checks FROM frequency_events WHERE start_utc >= ? ORDER BY start_utc DESC").use { ps ->
            ps.setLong(1, from.epochSecond)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(Row(Instant.ofEpochSecond(rs.getLong(1)), Instant.ofEpochSecond(rs.getLong(2)), rs.getInt(3) == 1, rs.getString(4), rs.getString(5), rs.getInt(6), rs.getString(7), rs.getInt(8)))
                    }
                }
            }
        }
    }

    fun put(start: Instant, end: Instant, settled: Boolean, body: String) = store.withConnection { c ->
        c.prepareStatement(
            "INSERT INTO frequency_events(start_utc, end_utc, settled, body) VALUES(?,?,?,?) " +
                "ON CONFLICT(start_utc) DO UPDATE SET end_utc = excluded.end_utc, settled = excluded.settled, body = excluded.body",
        ).use { ps ->
            ps.setLong(1, start.epochSecond); ps.setLong(2, end.epochSecond); ps.setInt(3, if (settled) 1 else 0); ps.setString(4, body)
            ps.executeUpdate()
        }
    }

    /** [checks] is how many of the planned checks are now behind it. */
    fun setNordic(start: Instant, nordic: String?, checks: Int) = setFindings("nordic", start, nordic, checks)

    fun setSchedule(start: Instant, schedule: String?, checks: Int) = setFindings("schedule", start, schedule, checks)

    private fun setFindings(column: String, start: Instant, json: String?, checks: Int) {
        store.withConnection { c ->
            c.prepareStatement("UPDATE frequency_events SET $column = ?, ${column}_checks = ? WHERE start_utc = ?").use { ps ->
                ps.setString(1, json); ps.setInt(2, checks); ps.setLong(3, start.epochSecond)
                ps.executeUpdate()
            }
        }
    }

    fun delete(start: Instant) = store.withConnection { c ->
        c.prepareStatement("DELETE FROM frequency_events WHERE start_utc = ?").use { ps -> ps.setLong(1, start.epochSecond); ps.executeUpdate() }
    }

    fun deleteBefore(cutoff: Instant) = store.withConnection { c ->
        c.prepareStatement("DELETE FROM frequency_events WHERE start_utc < ?").use { ps -> ps.setLong(1, cutoff.epochSecond); ps.executeUpdate() }
    }
}

/**
 * Every minute, looks for new events in the stored frequency readings and saves them with the
 * changes around them. An event is updated until its data is in, and then left alone, so it stays
 * after the readings themselves are averaged away. The first round goes through every stored reading.
 */
class FrequencyEventLog(
    private val store: Store,
    private val clock: Clock,
    /** Unplanned outages around an event in the Nordic countries and on their links; null without an ENTSO-E key. */
    private val nordic: (suspend (FrequencyEvent) -> NordicFindings)? = null,
    /** How the schedules of the links out of the Nordic area changed at a given time; null without an ENTSO-E key. */
    private val schedules: (suspend (Instant) -> ScheduleFindings)? = null,
) {
    private val log = LoggerFactory.getLogger(FrequencyEventLog::class.java)
    private val events = EventStore(store)
    private val frequencyId = Registry.dataset("sys.frequency")!!.id
    private val kineticId = Registry.dataset("sys.kineticEnergy")!!.id
    private var scannedAll = false

    @Volatile var lastRun: Instant? = null
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var nordicLastSuccess: Instant? = null
        private set
    @Volatile var nordicNote: String? = null
        private set
    /** After a failed check, no new one before this. */
    private var nordicRetryAt: Instant = Instant.EPOCH
    @Volatile var schedulesLastSuccess: Instant? = null
        private set
    @Volatile var schedulesNote: String? = null
        private set
    private var schedulesRetryAt: Instant = Instant.EPOCH

    /** The ENTSO-E search runs beside the scan: it can take many minutes, and new events must not wait for it. */
    suspend fun run() = coroutineScope {
        launch { everyMinute("Frequency event log", { lastError = it }) { scan() } }
        if (nordic != null) launch { everyMinute("Nordic outage search", { if (it != null) nordicNote = it }) { checkNordic() } }
        if (schedules != null) launch { everyMinute("Nordic schedule search", { if (it != null) schedulesNote = it }) { checkSchedules() } }
    }

    private suspend fun everyMinute(what: String, report: (String?) -> Unit, block: suspend () -> Unit) {
        while (coroutineContext.isActive) {
            try {
                block()
                report(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e.message ?: e::class.simpleName)
                log.warn("{} failed: {}", what, e.message)
            }
            delay(Duration.ofMinutes(1).toMillis())
        }
    }

    internal fun scan() {
        val now = clock.instant()
        val window = if (scannedAll) Duration.ofHours(24) else Store.FULL_RETENTION
        val saved = events.since(now.minus(window).minus(Duration.ofDays(1)))
        val found = FrequencyDetector.detect(store.samples(frequencyId, now.minus(window), now))
        for (e in found) {
            val same = saved.filter { !it.start.isAfter(e.end.plusSeconds(FrequencyDetector.MERGE_S)) && !it.end.plusSeconds(FrequencyDetector.MERGE_S).isBefore(e.start) }
            if (same.any { it.settled }) continue
            // A late reading can move the start; the event keeps one row.
            same.filter { it.start != e.start }.forEach { events.delete(it.start) }
            val finland = FinlandChange.of(e, store)
            val age = Duration.between(e.end, now)
            val settled = age > SETTLE && (finland != null || age > GIVE_UP)
            events.put(e.start, e.end, settled, body(e, finland, settled).toString())
        }
        if (!scannedAll) events.deleteBefore(now.minus(KEEP))
        scannedAll = true
        lastRun = now
    }

    /** Messages are often published or corrected later, so each event is checked again after 6 and 24 hours. */
    internal suspend fun checkNordic() {
        val ask = nordic ?: return
        val now = clock.instant()
        if (now < nordicRetryAt) return
        val due = events.since(now.minus(Duration.ofDays(7))).filter { row ->
            row.settled && row.nordicChecks < CHECK_AFTER.size && Duration.between(row.end, now) >= CHECK_AFTER[row.nordicChecks]
        }
        // At most one event a round, so a backlog does not flood ENTSO-E.
        val row = due.firstOrNull() ?: return
        // An event found late (the first round after an install) needs one check, not all three.
        val checks = CHECK_AFTER.count { Duration.between(row.end, now) >= it }
        val event = eventOf(row)
            ?: return events.setNordic(row.start, row.nordic, checks)
        val findings = ask(event)
        nordicNote = "${findings.queries - findings.failed}/${findings.queries} queries ok" + (findings.lastError?.let { "; last error: $it" } ?: "")
        if (findings.failed == findings.queries) {
            nordicRetryAt = now.plus(Duration.ofMinutes(15))
            return
        }
        nordicLastSuccess = now
        events.setNordic(row.start, findings.json(now).toString(), checks)
    }

    private fun eventOf(row: EventStore.Row): FrequencyEvent? =
        FrequencyDetector.detect(store.samples(frequencyId, row.start.minusSeconds(3600), row.end)).firstOrNull { it.start == row.start }

    /** Schedules are known beforehand but corrected after intraday trade, so they are read again after a day. */
    internal suspend fun checkSchedules() {
        val ask = schedules ?: return
        val now = clock.instant()
        if (now < schedulesRetryAt) return
        val row = events.since(now.minus(Duration.ofDays(7))).firstOrNull { row ->
            row.settled && row.scheduleChecks < SCHEDULES_AFTER.size && Duration.between(row.end, now) >= SCHEDULES_AFTER[row.scheduleChecks]
        } ?: return
        val checks = SCHEDULES_AFTER.count { Duration.between(row.end, now) >= it }
        // Away from a market period change there is no schedule change to look at.
        val at = eventOf(row)?.let(::boundaryTime) ?: return events.setSchedule(row.start, row.schedule, checks)
        val findings = ask(at)
        schedulesNote = "${findings.queries - findings.failed}/${findings.queries} queries ok, ${findings.links.size} links" +
            (if (findings.missing.isEmpty()) "" else "; no schedule: ${findings.missing.joinToString()}") +
            (findings.lastError?.let { "; last error: $it" } ?: "")
        if (findings.failed == findings.queries) {
            schedulesRetryAt = now.plus(Duration.ofMinutes(15))
            return
        }
        schedulesLastSuccess = now
        events.setSchedule(row.start, findings.json(now).toString(), checks)
    }

    private fun body(e: FrequencyEvent, finland: FinlandChange?, settled: Boolean): JsonObject = buildJsonObject {
        put("start", e.start.toString())
        put("end", e.end.toString())
        put("settled", settled)
        put("readingsOutside", e.readingsOutside)
        put("direction", if (e.over) "over" else "under")
        put("extremeHz", e.extreme.value)
        put("extremeAt", e.extreme.start.toString())
        put("sudden", e.sudden)
        putJsonObject("change") {
            put("from", e.from.start.toString())
            put("fromHz", e.from.value)
            put("to", e.to.start.toString())
            put("toHz", e.to.value)
        }
        put("marketBoundary", marketBoundary(e))
        put("kineticEnergyGws", store.samples(kineticId, e.start.minusSeconds(3600), e.start).lastOrNull()?.value)
        put("cause", (finland?.cause ?: Cause.UNKNOWN).name.lowercase())
        put("finlandMw", finland?.contributionMw?.roundToInt())
        put("neededMw", (abs(e.changeHz) * FinlandChange.NORDIC_MW_PER_HZ).roundToInt())
        putJsonArray("changes") {
            finland?.changes?.forEach { c ->
                addJsonObject {
                    put("key", c.key)
                    put("beforeMw", c.before.roundToInt())
                    put("afterMw", c.after.roundToInt())
                }
            }
        }
    }

    /** `/events`: newest first. `nordic` and `schedule` are null until ENTSO-E has been asked. */
    fun json(days: Long): JsonObject {
        val now = clock.instant()
        return buildJsonObject {
            put("generatedAt", now.toString())
            put("days", days)
            putJsonArray("band") { add(FrequencyDetector.LOW_HZ); add(FrequencyDetector.HIGH_HZ) }
            put("jumpHz", FrequencyDetector.JUMP_HZ)
            put("source", "Fingrid (CC BY 4.0), ENTSO-E")
            putJsonArray("events") {
                events.since(now.minus(Duration.ofDays(days))).forEach { row ->
                    val nordic: JsonElement = row.nordic?.let(Json::parseToJsonElement) ?: JsonNull
                    val schedule: JsonElement = row.schedule?.let(Json::parseToJsonElement) ?: JsonNull
                    add(JsonObject(Json.parseToJsonElement(row.body).jsonObject + mapOf("nordic" to nordic, "schedule" to schedule)))
                }
            }
        }
    }

    companion object {
        /** Fingrid's 3-minute series are polled every 3 to 6 minutes, so by now the values after the event are in. */
        private val SETTLE: Duration = Duration.ofMinutes(30)
        private val GIVE_UP: Duration = Duration.ofHours(3)
        val KEEP: Duration = Duration.ofDays(400)
        private val SCHEDULES_AFTER = listOf(Duration.ofMinutes(30), Duration.ofHours(24))
        private val CHECK_AFTER = listOf(Duration.ofMinutes(30), Duration.ofHours(6), Duration.ofHours(24))
    }
}
