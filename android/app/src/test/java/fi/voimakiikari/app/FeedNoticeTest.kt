package fi.voimakiikari.app

import fi.voimakiikari.app.data.AppJson
import fi.voimakiikari.app.data.Snapshot
import fi.voimakiikari.app.domain.FeedNotice
import fi.voimakiikari.app.domain.feedNotices
import fi.voimakiikari.app.domain.isMaintenanceResponse
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun maintenanceComesFirst() {
        val status = AppJson.decodeFromString<Snapshot>("""{"serverStatus":{"fingrid":{"state":"off"}}}""").serverStatus
        assertEquals(listOf(FeedNotice.ServerMaintenance, FeedNotice.FingridOff), feedNotices(status, maintenance = true))
        assertEquals(listOf(FeedNotice.ServerMaintenance), feedNotices(null, maintenance = true))
    }

    @Test
    fun recognisesCaddysMaintenanceAnswer() {
        assertTrue(isMaintenanceResponse(503, """{"maintenance":true,"retryAfterSeconds":30}"""))
        assertFalse(isMaintenanceResponse(503, "Service Unavailable"))
        assertFalse(isMaintenanceResponse(503, """{"maintenance":false}"""))
        assertFalse(isMaintenanceResponse(502, """{"maintenance":true}"""))
        assertFalse(isMaintenanceResponse(503, null))
    }
}
