package fi.voimakiikari.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * Cookieless usage counts, kept in the server's own database and never sent anywhere.
 *
 * - Every API request is counted per day (Helsinki time), per client and per endpoint.
 *   The client is the app version from the app's User-Agent (`Voimakiikari/0.1.0-beta.6 (Android 15)`),
 *   `web mobile` / `web desktop` for the web app (header `X-Voimakiikari-Client: web`), `bot`, or `other`.
 * - Tabs: a history request may name the tab it is for in `X-Voimakiikari-View`.
 * - Daily visitors are estimated the way Plausible does it: a hash of a random daily salt,
 *   the IP address and the User-Agent. Only the hash is stored, never the IP or the User-Agent.
 *   When the day is over its hashes and its salt are deleted and only the count is kept,
 *   so nobody can be followed from one day to the next, and nothing is left that could
 *   be matched back to an address. A phone that changes network counts twice, and
 *   people behind one address with the same app version count once: it is an estimate.
 *
 * Counts are gathered in memory and written every minute by [flush].
 */
class UsageStats(
    private val store: Store,
    private val clock: Clock,
    val zone: ZoneId = HELSINKI,
    private val random: SecureRandom = SecureRandom(),
) {
    private val lock = Any()
    private var day: LocalDate? = null
    private var salt: ByteArray = ByteArray(0)
    private val counts = HashMap<Triple<LocalDate, String, String>, Long>()
    private val newVisitors = ArrayList<Triple<LocalDate, String, String>>()
    private val seenToday = HashSet<String>()
    private val clientsToday = HashSet<String>()

    init {
        store.withConnection { c ->
            c.createStatement().use { st ->
                st.execute(
                    """CREATE TABLE IF NOT EXISTS usage_daily(
                        day TEXT NOT NULL, client TEXT NOT NULL, metric TEXT NOT NULL, count INTEGER NOT NULL,
                        PRIMARY KEY(day, client, metric)) WITHOUT ROWID""",
                )
                st.execute(
                    """CREATE TABLE IF NOT EXISTS usage_visitors(
                        day TEXT NOT NULL, client TEXT NOT NULL, hash TEXT NOT NULL,
                        PRIMARY KEY(day, client, hash)) WITHOUT ROWID""",
                )
                st.execute("CREATE TABLE IF NOT EXISTS usage_salt(day TEXT PRIMARY KEY, salt BLOB NOT NULL)")
            }
        }
    }

    fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), zone)

    /** Counts one API request. [endpoint] is `snapshot` or `history`. */
    fun record(endpoint: String, ip: String?, userAgent: String?, clientHeader: String?, view: String?) {
        val today = today()
        val client = classifyClient(userAgent, clientHeader)
        synchronized(lock) {
            if (day != today) startDay(today)
            // A flood of made-up version strings must not fill the table.
            val c = if (client in clientsToday || clientsToday.size < MAX_CLIENTS_PER_DAY) client.also { clientsToday += it } else "other"
            add(today, c, "requests")
            add(today, c, endpoint)
            normalizeView(view)?.let { add(today, c, "view:$it") }
            val hash = visitorHash(salt, ip.orEmpty(), userAgent.orEmpty())
            if (seenToday.add("$c\u0000$hash")) newVisitors += Triple(today, c, hash)
        }
    }

    /** Writes what [record] gathered, and closes finished days: their hashes and salts are deleted. */
    fun flush() {
        val today = today()
        val (pendingCounts, pendingVisitors) = synchronized(lock) {
            val pc = counts.toMap(); counts.clear()
            val pv = newVisitors.toList(); newVisitors.clear()
            pc to pv
        }
        store.withConnection { c ->
            transaction(c) {
                if (pendingCounts.isNotEmpty()) c.prepareStatement(
                    "INSERT INTO usage_daily(day, client, metric, count) VALUES(?,?,?,?) " +
                        "ON CONFLICT(day, client, metric) DO UPDATE SET count = count + excluded.count",
                ).use { ps ->
                    pendingCounts.forEach { (k, n) ->
                        ps.setString(1, k.first.toString()); ps.setString(2, k.second); ps.setString(3, k.third); ps.setLong(4, n); ps.addBatch()
                    }
                    ps.executeBatch()
                }
                if (pendingVisitors.isNotEmpty()) c.prepareStatement(
                    "INSERT OR IGNORE INTO usage_visitors(day, client, hash) VALUES(?,?,?)",
                ).use { ps ->
                    pendingVisitors.forEach { (d, client, h) -> ps.setString(1, d.toString()); ps.setString(2, client); ps.setString(3, h); ps.addBatch() }
                    ps.executeBatch()
                }
                // Earlier days: keep only the number of visitors.
                val t = today.toString()
                c.prepareStatement(
                    "INSERT INTO usage_daily(day, client, metric, count) " +
                        "SELECT day, client, 'visitors', COUNT(*) FROM usage_visitors WHERE day < ? GROUP BY day, client " +
                        "ON CONFLICT(day, client, metric) DO UPDATE SET count = excluded.count",
                ).use { it.setString(1, t); it.executeUpdate() }
                c.prepareStatement("DELETE FROM usage_visitors WHERE day < ?").use { it.setString(1, t); it.executeUpdate() }
                c.prepareStatement("DELETE FROM usage_salt WHERE day < ?").use { it.setString(1, t); it.executeUpdate() }
            }
        }
    }

    /** Counts from [from] to today, with today's visitors counted so far. Flushes first. */
    fun rows(from: LocalDate): List<UsageRow> {
        flush()
        return store.withConnection { c ->
            buildList {
                c.prepareStatement("SELECT day, client, metric, count FROM usage_daily WHERE day >= ?").use { ps ->
                    ps.setString(1, from.toString())
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(UsageRow(LocalDate.parse(rs.getString(1)), rs.getString(2), rs.getString(3), rs.getLong(4)))
                    }
                }
                c.prepareStatement("SELECT day, client, COUNT(*) FROM usage_visitors WHERE day >= ? GROUP BY day, client").use { ps ->
                    ps.setString(1, from.toString())
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(UsageRow(LocalDate.parse(rs.getString(1)), rs.getString(2), "visitors", rs.getLong(3)))
                    }
                }
            }
        }
    }

    private fun add(d: LocalDate, client: String, metric: String) {
        val k = Triple(d, client, metric)
        counts[k] = (counts[k] ?: 0L) + 1
    }

    /** Takes today's salt from the database (kept across restarts) or makes a new one. */
    private fun startDay(today: LocalDate) {
        day = today
        seenToday.clear()
        clientsToday.clear()
        salt = store.withConnection { c ->
            c.prepareStatement("SELECT salt FROM usage_salt WHERE day = ?").use { ps ->
                ps.setString(1, today.toString())
                ps.executeQuery().use { rs -> if (rs.next()) rs.getBytes(1) else null }
            } ?: ByteArray(32).also { fresh ->
                random.nextBytes(fresh)
                c.prepareStatement("INSERT OR REPLACE INTO usage_salt(day, salt) VALUES(?,?)").use { ps ->
                    ps.setString(1, today.toString()); ps.setBytes(2, fresh); ps.executeUpdate()
                }
            }
        }
    }

    private fun transaction(c: Connection, block: () -> Unit) {
        c.autoCommit = false
        try {
            block(); c.commit()
        } catch (e: Exception) {
            c.rollback(); throw e
        } finally {
            c.autoCommit = true
        }
    }

    companion object {
        val HELSINKI: ZoneId = ZoneId.of("Europe/Helsinki")
        const val MAX_CLIENTS_PER_DAY = 60
        val VIEWS = setOf("status", "transfers", "production", "consumption", "system", "market", "control")

        private val APP_UA = Regex("""^Voimakiikari/([0-9A-Za-z.+\-]{1,32})(?:\s*\((Android|iOS)\b)?""")
        private val BOT_UA = Regex("""bot|crawl|spider|slurp|curl|wget|python|go-http|java/|monitor|uptime|headless|scan""", RegexOption.IGNORE_CASE)

        /** The client a request is counted under. Never includes anything but a version and a platform. */
        fun classifyClient(userAgent: String?, clientHeader: String?): String {
            val ua = userAgent?.trim().orEmpty()
            APP_UA.find(ua)?.let { m ->
                val platform = m.groupValues[2].lowercase().ifEmpty { "app" }
                return "$platform ${m.groupValues[1]}"
            }
            if (clientHeader?.trim().equals("web", ignoreCase = true)) {
                return if (ua.contains("Mobi")) "web mobile" else "web desktop"
            }
            // App versions released before usage stats send OkHttp's own User-Agent.
            if (ua.startsWith("okhttp/")) return "android (older)"
            if (ua.isEmpty() || BOT_UA.containsMatchIn(ua)) return "bot"
            return "other"
        }

        fun normalizeView(view: String?): String? = view?.trim()?.lowercase()?.takeIf { it in VIEWS }

        fun visitorHash(salt: ByteArray, ip: String, userAgent: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(salt); md.update(ip.toByteArray()); md.update(0); md.update(userAgent.toByteArray())
            return md.digest().copyOf(12).joinToString("") { "%02x".format(it) }
        }
    }
}

data class UsageRow(val day: LocalDate, val client: String, val metric: String, val count: Long)
