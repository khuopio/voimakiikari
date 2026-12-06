package fi.voimakiikari.app.domain

import fi.voimakiikari.app.data.ServerStatus
import java.time.Instant

/** A problem with one of the server's data feeds that is worth a note in the app. */
sealed interface FeedNotice {
    data class FingridPaused(val until: Instant?) : FeedNotice
    data class FingridDegraded(val staleDatasets: Int) : FeedNotice
    data object FingridOff : FeedNotice
    data object PricesFailing : FeedNotice
}

/**
 * Notes to show for [status], most serious first. A missing ENTSO-E key is not a problem
 * (prices simply are not offered yet), and unknown states from a newer server are ignored.
 */
fun feedNotices(status: ServerStatus?): List<FeedNotice> {
    if (status == null) return emptyList()
    val notices = mutableListOf<FeedNotice>()
    when (status.fingrid?.state) {
        "paused" -> notices += FeedNotice.FingridPaused(parseInstant(status.fingrid?.pausedUntil))
        "degraded" -> notices += FeedNotice.FingridDegraded(status.fingrid?.staleDatasets ?: 0)
        "off" -> notices += FeedNotice.FingridOff
    }
    if (status.entsoe?.state == "failing") notices += FeedNotice.PricesFailing
    return notices
}
