package fi.voimakiikari.app

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.FeedNotice
import fi.voimakiikari.app.domain.feedNotices
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FeedNoticeTest {
    private fun notices(json: String) = feedNotices(AppJson.decodeFromString<Snapshot>(json).serverStatus)

    @Test
    fun healthyFeedsAndMissingPriceKeyGiveNoNote() {
        assertEquals(
            emptyList<FeedNotice>(),
            notices("""{"serverStatus":{"status":"ok","fingrid":{"state":"ok","staleDatasets":0},"entsoe":{"state":"not_configured"}}}"""),
        )
        assertEquals(emptyList<FeedNotice>(), notices("{}"))
    }

    @Test
    fun problemsAreReportedMostSeriousFirst() {
        assertEquals(
            listOf(FeedNotice.FingridPaused(Instant.parse("2026-12-06T19:00:00Z")), FeedNotice.PricesFailing),
            notices(
                """{"serverStatus":{"status":"degraded","fingrid":{"state":"paused","staleDatasets":3,"pausedUntil":"2026-12-06T19:00:00Z"},"entsoe":{"state":"failing"}}}""",
            ),
        )
        assertEquals(
            listOf(FeedNotice.FingridDegraded(2)),
            notices("""{"serverStatus":{"fingrid":{"state":"degraded","staleDatasets":2}}}"""),
        )
        assertEquals(listOf(FeedNotice.FingridOff), notices("""{"serverStatus":{"fingrid":{"state":"off"}}}"""))
    }
}
