package fi.voimakiikari.server

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The private usage page (path from `STATS_PATH`). Plain HTML with inline styles and no
 * scripts, so it works under the web domain's Content-Security-Policy.
 */
object StatsPage {
    private val DAY = DateTimeFormatter.ofPattern("EEE d.M.", java.util.Locale.forLanguageTag("fi"))
    private val DATE = DateTimeFormatter.ofPattern("d.M.yyyy")

    private fun platform(client: String) = when {
        client.startsWith("android") || client.startsWith("app ") -> "Android"
        client.startsWith("ios") -> "iOS"
        client.startsWith("web") -> "Web"
        else -> "Other"
    }

    fun render(
        rows: List<UsageRow>,
        today: LocalDate,
        days: Int,
        releases: GitHubReleases?,
        zoneName: String,
    ): String {
        val from = today.minusDays(days - 1L)
        val visitors = rows.filter { it.metric == "visitors" }
        val requests = rows.filter { it.metric == "requests" }

        fun visitorsOn(d: LocalDate, filter: (UsageRow) -> Boolean = { true }) =
            visitors.filter { it.day == d && filter(it) }.sumOf { it.count }
        fun avg(n: Int): String {
            val ds = (1..n).map { today.minusDays(it.toLong()) }.filter { !it.isBefore(from) }
            if (ds.isEmpty()) return "–"
            return "%.1f".format(java.util.Locale.ROOT, ds.sumOf { visitorsOn(it) }.toDouble() / ds.size)
        }

        val sb = StringBuilder()
        sb.append(
            """<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>Voimakiikari usage</title>
<style>
body{font-family:system-ui,sans-serif;margin:1.5rem auto;max-width:960px;padding:0 1rem;color:#1b1b1b;background:#fafafa}
h1{font-size:1.4rem}h2{font-size:1.1rem;margin-top:2rem}
table{border-collapse:collapse;width:100%;font-size:.9rem;background:#fff}
th,td{padding:.3rem .5rem;border-bottom:1px solid #e3e3e3;text-align:right;white-space:nowrap}
th:first-child,td:first-child{text-align:left}
.tiles{display:flex;flex-wrap:wrap;gap:.75rem}.tile{background:#fff;border:1px solid #e3e3e3;border-radius:8px;padding:.6rem .9rem;min-width:9rem}
.tile b{display:block;font-size:1.5rem}.muted{color:#666;font-size:.85rem}
.bar{display:inline-block;height:.7rem;background:#1565C0;border-radius:2px;vertical-align:middle}
.wrap{overflow-x:auto}
@media (prefers-color-scheme:dark){body{background:#121212;color:#e6e6e6}table,.tile{background:#1e1e1e}th,td,.tile{border-color:#333}.muted{color:#aaa}.bar{background:#64B5F6}}
</style></head><body>
<h1>Voimakiikari usage</h1>
<p class="muted">Days in $zoneName time. Visitors are a daily estimate from a salted hash that changes every day; no cookies, IP addresses or IDs are stored.</p>
""",
        )

        // Summary tiles.
        sb.append("""<div class="tiles">""")
        tile(sb, "Visitors today (so far)", visitorsOn(today).toString())
        tile(sb, "Visitors yesterday", visitorsOn(today.minusDays(1)).toString())
        tile(sb, "Daily average, 7 days", avg(7))
        tile(sb, "Daily average, 30 days", avg(30))
        tile(sb, "API requests today", requests.filter { it.day == today }.sumOf { it.count }.toString())
        releases?.releases?.takeIf { it.isNotEmpty() }?.let { tile(sb, "APK downloads (GitHub)", it.sumOf { r -> r.apkDownloads }.toString()) }
        sb.append("</div>")

        // Per day.
        val platforms = listOf("Android", "Web", "iOS", "Other").filter { p -> p in setOf("Android", "Web") || visitors.any { platform(it.client) == p } }
        val maxDay = (0 until days).maxOfOrNull { visitorsOn(today.minusDays(it.toLong())) }?.coerceAtLeast(1) ?: 1
        sb.append("<h2>Visitors per day</h2><div class=\"wrap\"><table><tr><th>Day</th><th>All</th>")
        platforms.forEach { sb.append("<th>").append(it).append("</th>") }
        sb.append("<th>Requests</th><th></th></tr>")
        for (i in 0 until days) {
            val d = today.minusDays(i.toLong())
            val all = visitorsOn(d)
            sb.append("<tr><td>").append(esc(d.format(DAY))).append("</td><td><b>").append(all).append("</b></td>")
            platforms.forEach { p -> sb.append("<td>").append(visitorsOn(d) { platform(it.client) == p }).append("</td>") }
            sb.append("<td>").append(requests.filter { it.day == d }.sumOf { it.count }).append("</td>")
            sb.append("<td style=\"width:30%;text-align:left\"><span class=\"bar\" style=\"width:")
                .append("%.1f".format(java.util.Locale.ROOT, 100.0 * all / maxDay)).append("%\"></span></td></tr>")
        }
        sb.append("</table></div>")

        // Per client version.
        val clients = rows.map { it.client }.distinct()
        data class ClientLine(val client: String, val today: Long, val yesterday: Long, val avg7: Double, val requests: Long, val lastSeen: LocalDate)
        val lines = clients.map { c ->
            val mine = rows.filter { it.client == c }
            val v = mine.filter { it.metric == "visitors" }
            ClientLine(
                client = c,
                today = v.filter { it.day == today }.sumOf { it.count },
                yesterday = v.filter { it.day == today.minusDays(1) }.sumOf { it.count },
                avg7 = (1..7).sumOf { k -> v.filter { it.day == today.minusDays(k.toLong()) }.sumOf { it.count } } / 7.0,
                requests = mine.filter { it.metric == "requests" }.sumOf { it.count },
                lastSeen = mine.maxOf { it.day },
            )
        }.sortedWith { a, b ->
            val pa = platform(a.client); val pb = platform(b.client)
            if (pa != pb) PLATFORM_ORDER.indexOf(pa) - PLATFORM_ORDER.indexOf(pb) else compareVersionsDesc(a.client, b.client)
        }
        sb.append("<h2>By version, last $days days</h2><div class=\"wrap\"><table><tr><th>Client</th><th>Visitors today</th>")
            .append("<th>Yesterday</th><th>7-day avg</th><th>Requests</th><th>Last seen</th></tr>")
        lines.forEach { l ->
            sb.append("<tr><td>").append(esc(l.client)).append("</td><td>").append(l.today).append("</td><td>").append(l.yesterday)
                .append("</td><td>").append("%.1f".format(java.util.Locale.ROOT, l.avg7)).append("</td><td>").append(l.requests)
                .append("</td><td>").append(esc(l.lastSeen.format(DATE))).append("</td></tr>")
        }
        if (lines.isEmpty()) sb.append("<tr><td colspan=\"6\">No requests counted yet.</td></tr>")
        sb.append("</table></div>")

        // Tabs (web only: the Android app refreshes its charts in the background, so its requests do not say which tab is open).
        val views = rows.filter { it.metric.startsWith("view:") && platform(it.client) == "Web" }
        sb.append("<h2>Web app tab loads, last $days days</h2>")
        sb.append("<p class=\"muted\">Counted when a tab loads its charts. The Android app refreshes its charts in the background, so it is not counted here.</p>")
        sb.append("<div class=\"wrap\"><table><tr><th>Tab</th><th>Mobile</th><th>Desktop</th><th>All</th></tr>")
        views.groupBy { it.metric.removePrefix("view:") }.toList().sortedByDescending { (_, r) -> r.sumOf { it.count } }.forEach { (v, r) ->
            sb.append("<tr><td>").append(esc(v)).append("</td><td>").append(r.filter { it.client == "web mobile" }.sumOf { it.count })
                .append("</td><td>").append(r.filter { it.client == "web desktop" }.sumOf { it.count })
                .append("</td><td>").append(r.sumOf { it.count }).append("</td></tr>")
        }
        if (views.isEmpty()) sb.append("<tr><td colspan=\"4\">No tab loads counted yet.</td></tr>")
        sb.append("</table></div>")

        // GitHub downloads.
        if (releases != null) {
            sb.append("<h2>APK downloads from GitHub releases</h2>")
            if (releases.releases.isEmpty()) {
                sb.append("<p class=\"muted\">Not read yet").append(releases.lastError?.let { ": " + esc(it) } ?: ".").append("</p>")
            } else {
                sb.append("<div class=\"wrap\"><table><tr><th>Release</th><th>Published</th><th>Downloads</th></tr>")
                releases.releases.forEach { r ->
                    sb.append("<tr><td>").append(esc(r.tag)).append(if (r.prerelease) " <span class=\"muted\">pre</span>" else "")
                        .append("</td><td>").append(r.publishedAt?.atZone(UsageStats.HELSINKI)?.toLocalDate()?.format(DATE) ?: "–")
                        .append("</td><td>").append(r.apkDownloads).append("</td></tr>")
                }
                sb.append("</table></div><p class=\"muted\">From GitHub, read hourly")
                releases.fetchedAt?.let { sb.append(", last at ").append(esc(it.atZone(UsageStats.HELSINKI).toLocalTime().withNano(0).toString())) }
                sb.append(".</p>")
            }
        }
        sb.append("<p class=\"muted\">Showing $days days. Add <code>?days=90</code> to the address for more.</p></body></html>")
        return sb.toString()
    }

    private val PLATFORM_ORDER = listOf("Android", "iOS", "Web", "Other")

    private fun tile(sb: StringBuilder, label: String, value: String) {
        sb.append("<div class=\"tile\"><span class=\"muted\">").append(esc(label)).append("</span><b>").append(esc(value)).append("</b></div>")
    }

    /** Newest app version first: compares the numeric parts, then the rest. */
    internal fun compareVersionsDesc(a: String, b: String): Int {
        fun parts(s: String) = Regex("""\d+|[^\d.\-\s]+""").findAll(s).map { it.value }.toList()
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i) ?: return 1
            val y = pb.getOrNull(i) ?: return -1
            val c = if (x.all(Char::isDigit) && y.all(Char::isDigit)) x.toBigInteger().compareTo(y.toBigInteger()) else x.compareTo(y)
            if (c != 0) return -c
        }
        return 0
    }

    fun esc(s: String): String = buildString(s.length) {
        s.forEach { ch ->
            when (ch) {
                '<' -> append("&lt;"); '>' -> append("&gt;"); '&' -> append("&amp;"); '"' -> append("&quot;"); '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
