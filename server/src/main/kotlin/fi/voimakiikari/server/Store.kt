package fi.voimakiikari.server

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.time.Duration
import java.time.Instant

/**
 * Time-series store on SQLite. Times are stored as epoch seconds (UTC).
 *
 * - `samples`: measured values at full resolution, kept 7 days ([FULL_RETENTION]).
 * - `samples_15m`: 15-minute averages of measured values, kept 30 days.
 * - `forecasts`: forecasts and published-ahead capacities; a newer fetch replaces the value for the same period.
 * - `prices`: day-ahead (and later imbalance) prices.
 *
 * One connection guarded by a lock is plenty for one poller and a few reads a second.
 */
class Store(private val path: String) : AutoCloseable {
    private val conn: Connection
    private val lock = Any()

    init {
        if (path != ":memory:") File(path).absoluteFile.parentFile?.mkdirs()
        conn = DriverManager.getConnection("jdbc:sqlite:$path")
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute(
                """CREATE TABLE IF NOT EXISTS samples(
                    dataset_id INTEGER NOT NULL, start_utc INTEGER NOT NULL, value REAL NOT NULL,
                    PRIMARY KEY(dataset_id, start_utc)) WITHOUT ROWID""",
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS samples_15m(
                    dataset_id INTEGER NOT NULL, start_utc INTEGER NOT NULL, value REAL NOT NULL,
                    PRIMARY KEY(dataset_id, start_utc)) WITHOUT ROWID""",
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS forecasts(
                    dataset_id INTEGER NOT NULL, start_utc INTEGER NOT NULL, value REAL NOT NULL, fetched_at INTEGER NOT NULL,
                    PRIMARY KEY(dataset_id, start_utc)) WITHOUT ROWID""",
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS prices(
                    type TEXT NOT NULL, start_utc INTEGER NOT NULL, end_utc INTEGER NOT NULL, eur_mwh REAL NOT NULL,
                    PRIMARY KEY(type, start_utc)) WITHOUT ROWID""",
            )
        }
    }

    fun upsertSamples(datasetId: Int, points: List<Point>) = batch(
        "INSERT INTO samples(dataset_id, start_utc, value) VALUES(?,?,?) " +
            "ON CONFLICT(dataset_id, start_utc) DO UPDATE SET value = excluded.value",
        points,
    ) { ps, p ->
        ps.setInt(1, datasetId); ps.setLong(2, p.start.epochSecond); ps.setDouble(3, p.value)
    }

    fun upsertForecasts(datasetId: Int, points: List<Point>, fetchedAt: Instant) = batch(
        "INSERT INTO forecasts(dataset_id, start_utc, value, fetched_at) VALUES(?,?,?,?) " +
            "ON CONFLICT(dataset_id, start_utc) DO UPDATE SET value = excluded.value, fetched_at = excluded.fetched_at",
        points,
    ) { ps, p ->
        ps.setInt(1, datasetId); ps.setLong(2, p.start.epochSecond); ps.setDouble(3, p.value); ps.setLong(4, fetchedAt.epochSecond)
    }

    fun upsertPrices(points: List<PricePoint>) = batch(
        "INSERT INTO prices(type, start_utc, end_utc, eur_mwh) VALUES(?,?,?,?) " +
            "ON CONFLICT(type, start_utc) DO UPDATE SET end_utc = excluded.end_utc, eur_mwh = excluded.eur_mwh",
        points,
    ) { ps, p ->
        ps.setString(1, p.type.db); ps.setLong(2, p.start.epochSecond); ps.setLong(3, p.end.epochSecond); ps.setDouble(4, p.eurMwh)
    }

    /** Latest measured value. */
    fun latestSample(datasetId: Int): Point? = queryPoints(
        "SELECT start_utc, value FROM samples WHERE dataset_id = ? ORDER BY start_utc DESC LIMIT 1",
        datasetId,
    ).firstOrNull()

    /** The forecast value whose period contains [at], or null if none was published. */
    fun forecastAt(datasetId: Int, at: Instant, periodMin: Int): Point? = queryPoints(
        "SELECT start_utc, value FROM forecasts WHERE dataset_id = ? AND start_utc <= ? AND start_utc > ? " +
            "ORDER BY start_utc DESC LIMIT 1",
        datasetId, at.epochSecond, at.epochSecond - periodMin * 60L,
    ).firstOrNull()

    fun samples(datasetId: Int, from: Instant, to: Instant): List<Point> = queryPoints(
        "SELECT start_utc, value FROM samples WHERE dataset_id = ? AND start_utc >= ? AND start_utc <= ? ORDER BY start_utc",
        datasetId, from.epochSecond, to.epochSecond,
    )

    /**
     * Every stored reading, unaveraged. Before the oldest reading still stored in the range, the 15-minute
     * averages, so the range has no hole where the readings themselves are gone.
     */
    fun samplesFull(datasetId: Int, from: Instant, to: Instant): List<Point> {
        val readings = samples(datasetId, from, to)
        val first = readings.firstOrNull()?.start ?: return samples15m(datasetId, from, to)
        val older = queryPoints(
            "SELECT start_utc, value FROM samples_15m WHERE dataset_id = ? AND start_utc >= ? AND start_utc <= ? ORDER BY start_utc",
            datasetId, from.epochSecond, first.epochSecond - 900,
        )
        return older + readings
    }

    /** 15-minute averages, using `samples` where it still holds data and `samples_15m` before that. */
    fun samples15m(datasetId: Int, from: Instant, to: Instant): List<Point> {
        val stored = queryPoints(
            "SELECT start_utc, value FROM samples_15m WHERE dataset_id = ? AND start_utc >= ? AND start_utc <= ?",
            datasetId, from.epochSecond, to.epochSecond,
        )
        val live = queryPoints(
            "SELECT (start_utc / 900) * 900 AS b, AVG(value) FROM samples WHERE dataset_id = ? AND start_utc >= ? AND start_utc <= ? " +
                "GROUP BY b",
            datasetId, from.epochSecond, to.epochSecond,
        )
        val merged = sortedMapOf<Instant, Double>()
        stored.forEach { merged[it.start] = it.value }
        live.forEach { merged[it.start] = it.value }
        return merged.map { (t, v) -> Point(t, v) }
    }

    fun forecasts(datasetId: Int, from: Instant, to: Instant): List<Point> = queryPoints(
        "SELECT start_utc, value FROM forecasts WHERE dataset_id = ? AND start_utc >= ? AND start_utc <= ? ORDER BY start_utc",
        datasetId, from.epochSecond, to.epochSecond,
    )

    fun lastSampleTime(datasetId: Int): Instant? = latestSample(datasetId)?.start

    /** Start of the furthest-ahead forecast period stored for the dataset. */
    fun lastForecastTime(datasetId: Int): Instant? = queryPoints(
        "SELECT start_utc, value FROM forecasts WHERE dataset_id = ? ORDER BY start_utc DESC LIMIT 1",
        datasetId,
    ).firstOrNull()?.start

    /** End of the last price period stored for [type]. */
    fun lastPriceEnd(type: PriceType): Instant? = synchronized(lock) {
        conn.prepareStatement("SELECT MAX(end_utc) FROM prices WHERE type = ?").use { ps ->
            ps.setString(1, type.db)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1).takeUnless { rs.wasNull() }?.let(Instant::ofEpochSecond) else null }
        }
    }

    fun prices(type: PriceType, from: Instant, to: Instant): List<PricePoint> = synchronized(lock) {
        conn.prepareStatement(
            "SELECT start_utc, end_utc, eur_mwh FROM prices WHERE type = ? AND start_utc >= ? AND start_utc <= ? ORDER BY start_utc",
        ).use { ps ->
            ps.setString(1, type.db); ps.setLong(2, from.epochSecond); ps.setLong(3, to.epochSecond)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(PricePoint(Instant.ofEpochSecond(rs.getLong(1)), Instant.ofEpochSecond(rs.getLong(2)), rs.getDouble(3), type))
                    }
                }
            }
        }
    }

    fun priceAt(type: PriceType, at: Instant): PricePoint? = synchronized(lock) {
        conn.prepareStatement(
            "SELECT start_utc, end_utc, eur_mwh FROM prices WHERE type = ? AND start_utc <= ? AND end_utc > ? ORDER BY start_utc DESC LIMIT 1",
        ).use { ps ->
            ps.setString(1, type.db); ps.setLong(2, at.epochSecond); ps.setLong(3, at.epochSecond)
            ps.executeQuery().use { rs ->
                if (rs.next()) PricePoint(Instant.ofEpochSecond(rs.getLong(1)), Instant.ofEpochSecond(rs.getLong(2)), rs.getDouble(3), type) else null
            }
        }
    }

    /**
     * Rolls full-resolution samples into 15-minute averages, then applies retention:
     * 7 days for samples and forecasts (future forecasts are kept), 30 days for 15-minute averages and prices.
     */
    fun maintain(now: Instant, fullRetention: Duration = FULL_RETENTION, coarseRetention: Duration = Duration.ofDays(30)) =
        synchronized(lock) {
            // On a quarter-hour boundary, so a half-deleted quarter is never averaged again from what is left of it.
            val fullCutoff = Math.floorDiv(now.minus(fullRetention).epochSecond, 900L) * 900
            val coarseCutoff = now.minus(coarseRetention).epochSecond
            val lastCompleteBucket = (now.epochSecond / 900) * 900
            conn.autoCommit = false
            try {
                conn.createStatement().use { st ->
                    st.executeUpdate(
                        "INSERT INTO samples_15m(dataset_id, start_utc, value) " +
                            "SELECT dataset_id, (start_utc / 900) * 900 AS b, AVG(value) FROM samples " +
                            "WHERE start_utc < $lastCompleteBucket GROUP BY dataset_id, b " +
                            "ON CONFLICT(dataset_id, start_utc) DO UPDATE SET value = excluded.value",
                    )
                    st.executeUpdate("DELETE FROM samples WHERE start_utc < $fullCutoff")
                    st.executeUpdate("DELETE FROM forecasts WHERE start_utc < $fullCutoff")
                    st.executeUpdate("DELETE FROM samples_15m WHERE start_utc < $coarseCutoff")
                    st.executeUpdate("DELETE FROM prices WHERE end_utc < $coarseCutoff")
                }
                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            } finally {
                conn.autoCommit = true
            }
        }

    /** Database file plus its WAL, in bytes; null for an in-memory store. */
    fun sizeBytes(): Long? =
        if (path == ":memory:") null else listOf("", "-wal", "-shm").sumOf { File(path + it).takeIf(File::isFile)?.length() ?: 0L }

    /** Writes a consistent, compacted copy of the database to [target], which must not exist. */
    fun backupTo(target: File) = synchronized(lock) {
        conn.prepareStatement("VACUUM INTO ?").use { ps ->
            ps.setString(1, target.path)
            ps.execute()
        }
    }

    override fun close() = synchronized(lock) { conn.close() }

    /** Runs [block] with the connection, under the store's lock. For [UsageStats], which keeps its own tables. */
    internal fun <T> withConnection(block: (Connection) -> T): T = synchronized(lock) { block(conn) }

    private fun <T> batch(sql: String, items: List<T>, bind: (PreparedStatement, T) -> Unit) {
        if (items.isEmpty()) return
        synchronized(lock) {
            conn.autoCommit = false
            try {
                conn.prepareStatement(sql).use { ps ->
                    for (item in items) {
                        bind(ps, item); ps.addBatch()
                    }
                    ps.executeBatch()
                }
                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            } finally {
                conn.autoCommit = true
            }
        }
    }

    private fun queryPoints(sql: String, vararg args: Any): List<Point> = synchronized(lock) {
        conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a ->
                when (a) {
                    is Int -> ps.setInt(i + 1, a)
                    is Long -> ps.setLong(i + 1, a)
                    else -> ps.setObject(i + 1, a)
                }
            }
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(Point(Instant.ofEpochSecond(rs.getLong(1)), rs.getDouble(2))) }
            }
        }
    }

    companion object {
        /** How long every reading is kept before only its 15-minute average remains. */
        val FULL_RETENTION: Duration = Duration.ofDays(7)
    }
}
