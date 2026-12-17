package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.ServerStatus
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/** A problem with one of the server's data feeds that is worth a note in the app. */
sealed interface FeedNotice {
    /** The server is being updated or restarted; the app shows its cached data meanwhile. */
    data object ServerMaintenance : FeedNotice
    data class FingridPaused(val until: Instant?) : FeedNotice
    data class FingridDegraded(val staleDatasets: Int) : FeedNotice
    data object FingridOff : FeedNotice
    data object PricesFailing : FeedNotice
}

/**
 * Notes to show for [status], most serious first. A missing ENTSO-E key is not a problem
 * (prices simply are not offered yet), and unknown states from a newer server are ignored.
 * [maintenance] puts the "server is being updated" note first.
 */
fun feedNotices(status: ServerStatus?, maintenance: Boolean = false): List<FeedNotice> {
    val notices = mutableListOf<FeedNotice>()
    if (maintenance) notices += FeedNotice.ServerMaintenance
    if (status == null) return notices
    when (status.fingrid?.state) {
        "paused" -> notices += FeedNotice.FingridPaused(parseInstant(status.fingrid?.pausedUntil))
        "degraded" -> notices += FeedNotice.FingridDegraded(status.fingrid?.staleDatasets ?: 0)
        "off" -> notices += FeedNotice.FingridOff
    }
    if (status.entsoe?.state == "failing") notices += FeedNotice.PricesFailing
    return notices
}

/**
 * True for the answer Caddy gives while the cache server is down for an update, or while the
 * manual maintenance switch is on: HTTP 503 with `{"maintenance":true}` (see server/Caddyfile).
 */
fun isMaintenanceResponse(code: Int, body: String?): Boolean {
    if (code != 503 || body == null) return false
    return runCatching {
        AppJson.parseToJsonElement(body).jsonObject["maintenance"]?.jsonPrimitive?.booleanOrNull == true
    }.getOrDefault(false)
}
