package fi.voimakiikari.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsageTest {
    private val clock = MutableClock(Instant.parse("2026-12-17T20:00:00Z")) // 22:00 in Helsinki
    private val day = LocalDate.parse("2026-12-17")
    private val androidUa = "Voimakiikari/0.1.0-beta.7 (Android 15)"

    private fun count(rows: List<UsageRow>, client: String, metric: String, d: LocalDate = day) =
        rows.filter { it.client == client && it.metric == metric && it.day == d }.sumOf { it.count }

    @Test
    fun classifiesClients() {
        assertEquals("android 0.1.0-beta.7", UsageStats.classifyClient(androidUa, null))
        assertEquals("web mobile", UsageStats.classifyClient("Mozilla/5.0 (Linux; Android 14) Mobile Safari", "web"))
        assertEquals("web desktop", UsageStats.classifyClient("Mozilla/5.0 (Windows NT 10.0)", "web"))
        assertEquals("android (older)", UsageStats.classifyClient("okhttp/4.12.0", null))
        assertEquals("bot", UsageStats.classifyClient("curl/8.5", null))
        assertEquals("bot", UsageStats.classifyClient(null, null))
        assertEquals("other", UsageStats.classifyClient("Mozilla/5.0 (Windows NT 10.0)", null))
        // Nothing beyond a short version string ever becomes a client name.
        assertEquals("app 1.2", UsageStats.classifyClient("Voimakiikari/1.2<script>", null))
    }

    @Test
    fun countsRequestsVisitorsAndViews() {
        val store = tempStore()
        val usage = UsageStats(store, clock)
        repeat(3) { usage.record("snapshot", "10.0.0.1", androidUa, null, null) }
        usage.record("history", "10.0.0.1", androidUa, null, "Production")
        usage.record("history", "10.0.0.2", androidUa, null, "nonsense")
        usage.record("snapshot", "10.0.0.3", "Mozilla/5.0 (Windows NT 10.0)", "web", null)

        val rows = usage.rows(day)
        assertEquals(5, count(rows, "android 0.1.0-beta.7", "requests"))
        assertEquals(3, count(rows, "android 0.1.0-beta.7", "snapshot"))
        assertEquals(2, count(rows, "android 0.1.0-beta.7", "visitors"))
        assertEquals(1, count(rows, "android 0.1.0-beta.7", "view:production"))
        assertEquals(1, count(rows, "web desktop", "visitors"))
        assertTrue(rows.none { it.metric == "view:nonsense" })
    }

    @Test
    fun survivesRestartWithinADay() {
        val store = tempStore()
        UsageStats(store, clock).apply { record("snapshot", "10.0.0.1", androidUa, null, null); flush() }
        val again = UsageStats(store, clock)
        again.record("snapshot", "10.0.0.1", androidUa, null, null)
        val rows = again.rows(day)
        assertEquals(1, count(rows, "android 0.1.0-beta.7", "visitors"))
        assertEquals(2, count(rows, "android 0.1.0-beta.7", "requests"))
    }

    @Test
    fun finishedDaysKeepOnlyTheCount() {
        val store = tempStore()
        val usage = UsageStats(store, clock)
        usage.record("snapshot", "10.0.0.1", androidUa, null, null)
        usage.record("snapshot", "10.0.0.2", androidUa, null, null)
        usage.flush()
        clock.advance(Duration.ofHours(3)) // past midnight in Helsinki
        usage.record("snapshot", "10.0.0.1", androidUa, null, null)
        val rows = usage.rows(day)
        assertEquals(2, count(rows, "android 0.1.0-beta.7", "visitors"))
        assertEquals(1, count(rows, "android 0.1.0-beta.7", "visitors", day.plusDays(1)))
        store.withConnection { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM usage_visitors WHERE day < '2026-12-18'").use { it.next(); assertEquals(0, it.getInt(1)) }
                st.executeQuery("SELECT COUNT(*) FROM usage_salt WHERE day < '2026-12-18'").use { it.next(); assertEquals(0, it.getInt(1)) }
            }
        }
    }

    @Test
    fun capsMadeUpVersions() {
        val usage = UsageStats(tempStore(), clock)
        repeat(200) { usage.record("snapshot", "10.0.0.1", "Voimakiikari/9.$it (Android 15)", null, null) }
        assertTrue(usage.rows(day).map { it.client }.distinct().size <= UsageStats.MAX_CLIENTS_PER_DAY + 1)
    }

    @Test
    fun parsesGitHubReleases() {
        val json = """[{"tag_name":"v0.1.0-beta.2","published_at":"2026-12-07T10:00:00Z","prerelease":true,
            "assets":[{"name":"voimakiikari-0.1.0-beta.2.apk","download_count":12},{"name":"notes.txt","download_count":99}]}]"""
        val r = GitHubReleases.parse(json).single()
        assertEquals("v0.1.0-beta.2", r.tag)
        assertEquals(12, r.apkDownloads)
        assertTrue(r.prerelease)
    }

    @Test
    fun basicAuth() {
        assertTrue(statsAuthorized(null, null))
        assertFalse(statsAuthorized(null, "pw"))
        val ok = "Basic " + Base64.getEncoder().encodeToString("kauto:pw".toByteArray())
        val bad = "Basic " + Base64.getEncoder().encodeToString("kauto:nope".toByteArray())
        assertTrue(statsAuthorized(ok, "pw"))
        assertFalse(statsAuthorized(bad, "pw"))
    }

    @Test
    fun statsPageCountsAndIsNotIndexed() = testApplication {
        val store = tempStore()
        val usage = UsageStats(store, clock)
        application { module(ServerState(store, clock, null, null, "none", usage = usage, statsPath = "/test-stats")) }
        client.get("/snapshot") { header("User-Agent", androidUa) }
        client.get("/snapshot") { header("User-Agent", "Mozilla/5.0 (iPhone) Mobile"); header("X-Voimakiikari-Client", "web") }
        client.get("/health")
        val res = client.get("/test-stats")
        assertEquals(HttpStatusCode.OK, res.status)
        assertEquals("noindex, nofollow", res.headers["X-Robots-Tag"])
        val html = res.bodyAsText()
        assertTrue("android 0.1.0-beta.7" in html)
        assertTrue("web mobile" in html)
        assertTrue("noindex" in html)
        assertFalse("10.0.0" in html)
        val rows = usage.rows(day)
        assertEquals(2, rows.filter { it.metric == "requests" }.sumOf { it.count }) // /health is not counted
        assertEquals(HttpStatusCode.NotFound, client.get("/TEST-STATS").status)
    }

    @Test
    fun statsPageWithPassword() = testApplication {
        val store = tempStore()
        application { module(ServerState(store, clock, null, null, "none", usage = UsageStats(store, clock), statsPath = "/test-stats", statsPassword = "pw")) }
        val res = client.get("/test-stats")
        assertEquals(HttpStatusCode.Unauthorized, res.status)
        val ok = client.get("/test-stats") { header("Authorization", "Basic " + Base64.getEncoder().encodeToString("x:pw".toByteArray())) }
        assertEquals(HttpStatusCode.OK, ok.status)
    }

    @Test
    fun noStatsPageWithoutAPath() = testApplication {
        val store = tempStore()
        application { module(ServerState(store, clock, null, null, "none", usage = UsageStats(store, clock))) }
        assertEquals(HttpStatusCode.NotFound, client.get("/test-stats").status)
    }

    @Test
    fun noStatsWhenOff() = testApplication {
        application { module(ServerState(tempStore(), clock, null, null, "none")) }
        assertEquals(HttpStatusCode.NotFound, client.get("/test-stats").status)
        assertNull(null)
    }

    @Test
    fun newestVersionFirst() {
        assertTrue(StatsPage.compareVersionsDesc("android 0.1.0-beta.10", "android 0.1.0-beta.9") < 0)
    }
}
