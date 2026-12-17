package fi.voimakiikari.server

import java.time.Duration

/**
 * Server settings, read from environment variables only. API keys are never
 * read from files in the repository and never logged.
 */
data class Config(
    val fingridApiKey: String?,
    val entsoeApiKey: String?,
    val port: Int = 8080,
    val dbPath: String = "data/voimakiikari.db",
    val fingridBaseUrl: String = "https://data.fingrid.fi/api",
    val entsoeBaseUrl: String = "https://web-api.tp.entsoe.eu/api",
    /** Minimum time between two Fingrid calls. Fingrid allows one call per 2 s. */
    val fingridSpacing: Duration = Duration.ofMillis(2_100),
    /** Fingrid calls allowed in any rolling 24 h. Fingrid allows 10,000. */
    val fingridDailyBudget: Int = 9_500,
    /** `entsoe`, `none`, or `auto` (ENTSO-E when its key is set). */
    val priceSource: String = "auto",
    val pollingEnabled: Boolean = true,
    /** Where daily database snapshots go; empty turns them off. Defaults to `backup/` next to the database. */
    val backupDir: String? = null,
    val backupKeep: Int = 2,
    /** /history requests allowed per client IP per minute. */
    val historyPerMinute: Int = 120,
    /** Poll Olkiluoto unit output from tvo.fi. */
    val tvoEnabled: Boolean = true,
    val tvoInterval: Duration = Duration.ofMinutes(5),
    /** Count API use per day and client (see [UsageStats]). */
    val usageStatsEnabled: Boolean = true,
    /** Where the usage page is served, set in .env only; null means no page. */
    val statsPath: String? = null,
    /** If set, the usage page asks for it (HTTP basic auth, any user name). */
    val statsPassword: String? = null,
    /** GitHub repository whose release APK downloads the usage page shows; empty turns it off. */
    val githubRepo: String? = "khuopio/voimakiikari",
) {
    override fun toString(): String =
        "Config(fingridApiKey=${mask(fingridApiKey)}, entsoeApiKey=${mask(entsoeApiKey)}, port=$port, dbPath=$dbPath, " +
            "fingridBaseUrl=$fingridBaseUrl, fingridSpacing=$fingridSpacing, fingridDailyBudget=$fingridDailyBudget, " +
            "priceSource=$priceSource, pollingEnabled=$pollingEnabled, backupDir=${resolvedBackupDir() ?: "off"}, " +
            "backupKeep=$backupKeep, historyPerMinute=$historyPerMinute, tvoEnabled=$tvoEnabled, tvoInterval=$tvoInterval, " +
            "usageStatsEnabled=$usageStatsEnabled, statsPassword=${mask(statsPassword)}, githubRepo=${githubRepo ?: "off"})"

    fun resolvedBackupDir(): String? = when {
        backupDir == null -> java.io.File(dbPath).absoluteFile.parentFile?.resolve("backup")?.path
        backupDir.isBlank() || backupDir == "off" -> null
        else -> backupDir
    }

    companion object {
        private fun mask(key: String?) = if (key.isNullOrBlank()) "unset" else "set"

        fun fromEnv(env: Map<String, String> = System.getenv()): Config {
            fun str(name: String) = env[name]?.trim()?.takeIf { it.isNotEmpty() }
            val defaults = Config(null, null)
            return Config(
                fingridApiKey = str("FINGRID_API_KEY"),
                entsoeApiKey = str("ENTSOE_API_KEY"),
                port = str("PORT")?.toInt() ?: defaults.port,
                dbPath = str("DB_PATH") ?: defaults.dbPath,
                fingridBaseUrl = str("FINGRID_BASE_URL") ?: defaults.fingridBaseUrl,
                entsoeBaseUrl = str("ENTSOE_BASE_URL") ?: defaults.entsoeBaseUrl,
                fingridSpacing = str("FINGRID_SPACING_MS")?.let { Duration.ofMillis(it.toLong()) } ?: defaults.fingridSpacing,
                fingridDailyBudget = str("FINGRID_DAILY_BUDGET")?.toInt() ?: defaults.fingridDailyBudget,
                priceSource = str("PRICE_SOURCE")?.lowercase() ?: defaults.priceSource,
                pollingEnabled = str("POLLING_ENABLED")?.toBooleanStrictOrNull() ?: defaults.pollingEnabled,
                backupDir = env["BACKUP_DIR"]?.trim(),
                backupKeep = str("BACKUP_KEEP")?.toInt() ?: defaults.backupKeep,
                historyPerMinute = str("HISTORY_PER_MINUTE")?.toInt() ?: defaults.historyPerMinute,
                tvoEnabled = str("TVO_ENABLED")?.toBooleanStrictOrNull() ?: defaults.tvoEnabled,
                // Never faster than every 2 minutes: this is someone else's website.
                tvoInterval = str("TVO_POLL_MINUTES")?.toLong()?.coerceAtLeast(2)?.let { Duration.ofMinutes(it) } ?: defaults.tvoInterval,
                usageStatsEnabled = str("USAGE_STATS")?.toBooleanStrictOrNull() ?: defaults.usageStatsEnabled,
                statsPath = str("STATS_PATH")?.let { if (it.startsWith("/")) it else "/$it" },
                statsPassword = str("STATS_PASSWORD"),
                githubRepo = env["GITHUB_REPO"]?.trim()?.let { it.ifEmpty { null } } ?: defaults.githubRepo,
            )
        }
    }
}
