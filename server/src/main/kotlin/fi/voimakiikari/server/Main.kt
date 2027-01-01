package fi.voimakiikari.server

import fi.voimakiikari.registry.Registry
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.io.File
import java.time.Clock
import java.time.Duration
import io.ktor.server.cio.CIO as ServerCIO

fun main() {
    val log = LoggerFactory.getLogger("voimakiikari")
    val config = Config.fromEnv()
    log.info("Starting with {}", config)

    val clock = Clock.systemUTC()
    val store = Store(config.dbPath)
    val http = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000
            connectTimeoutMillis = 15_000
        }
        expectSuccess = false
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var poller: Poller? = null
    var limiter: RateLimiter? = null
    if (config.pollingEnabled) {
        val key = config.fingridApiKey
            ?: error("FINGRID_API_KEY is not set. Set it in the environment, or POLLING_ENABLED=false to serve stored data only.")
        limiter = RateLimiter(config.fingridSpacing, config.fingridDailyBudget, clock)
        val client = FingridClient(http, config.fingridBaseUrl, key, limiter)
        poller = Poller(Registry.datasets, client, store, clock)
        log.info("Polling {} Fingrid datasets, about {} calls a day", Registry.datasets.size, Registry.callsPerDay())
        scope.launch { poller.run() }
    }

    val priceSource = priceSourceFor(config, http)
    val pricePoller = PricePoller(priceSource, store, clock)
    scope.launch { pricePoller.run() }

    val tvo = if (config.tvoEnabled) TvoPoller(TvoClient(http)::fetch, store, clock, config.tvoInterval) else null
    tvo?.let { scope.launch { it.run() } }

    val units = config.entsoeApiKey?.let { key ->
        val client = EntsoeUnitClient(http, config.entsoeBaseUrl, key)
        EntsoeUnitPoller(client::nuclear, store, clock, note = { client.lastNote })
    }
    units?.let { scope.launch { it.run() } }

    val outages = config.entsoeApiKey?.let { key ->
        val client = EntsoeOutageClient(http, config.entsoeBaseUrl, key)
        val transmission = EntsoeTransmissionClient(http, config.entsoeBaseUrl, key)
        OutagePoller(
            client::fetch, clock, note = { client.lastNote },
            fetchTransmission = transmission::fetch, transmissionNote = { transmission.lastNote },
        )
    }
    outages?.let { scope.launch { it.run() } }

    val nordic = config.entsoeApiKey?.let { key ->
        val transmission = EntsoeTransmissionClient(http, config.entsoeBaseUrl, key)
        NordicOutageSearch(
            production = { area, from, to -> EntsoeOutageClient(http, config.entsoeBaseUrl, key, area).fetch(from, to) },
            link = { inArea, outArea, from, to -> transmission.fetchDirection(inArea, outArea, from, to).outages },
        )
    }
    val schedules = config.entsoeApiKey?.let { key -> NordicScheduleSearch(EntsoeScheduleClient(http, config.entsoeBaseUrl, key)::fetch) }
    val events = FrequencyEventLog(store, clock, nordic?.let { it::find }, schedules?.let { it::find })
    scope.launch { events.run() }

    val usage = if (config.usageStatsEnabled) UsageStats(store, clock) else null
    usage?.let { u ->
        scope.launch {
            while (true) {
                delay(Duration.ofMinutes(1).toMillis())
                runCatching { u.flush() }.onFailure { log.warn("Usage stats flush failed: {}", it.message) }
            }
        }
    }
    val releases = config.githubRepo?.takeIf { usage != null }?.let { GitHubReleases(http, it, clock) }
    releases?.let { scope.launch { it.run() } }

    val backups = config.resolvedBackupDir()?.let { Backups(store, File(it), clock, config.backupKeep) }
    scope.launch {
        while (true) {
            runCatching { store.maintain(clock.instant()) }.onFailure { log.warn("Maintenance failed: {}", it.message) }
            runCatching { backups?.runIfDue() }.onFailure { log.warn("Database snapshot failed: {}", it.message) }
            delay(Duration.ofMinutes(15).toMillis())
        }
    }

    val state = ServerState(store, clock, poller, limiter, priceSource.name, historyPerMinute = config.historyPerMinute, prices = pricePoller, tvo = tvo, units = units, outages = outages, events = events,
        usage = usage, releases = releases, statsPath = config.statsPath, statsPassword = config.statsPassword,
    )
    val server = embeddedServer(ServerCIO, port = config.port, host = "0.0.0.0") { module(state) }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            log.info("Shutting down")
            server.stop(1_000, 5_000)
            scope.cancel()
            runCatching { usage?.flush() }
            runCatching { store.close() }
        },
    )
    server.start(wait = true)
}
