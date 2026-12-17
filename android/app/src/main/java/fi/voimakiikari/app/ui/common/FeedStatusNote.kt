package fi.voimakiikari.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fi.voimakiikari.app.R
import fi.voimakiikari.app.domain.FeedNotice

/**
 * A slim note above every screen when the server is being updated or reports trouble with
 * its data feeds.
 */
@Composable
fun FeedStatusNote(notices: List<FeedNotice>, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            for (notice in notices) {
                Text(
                    when (notice) {
                        FeedNotice.ServerMaintenance -> stringResource(R.string.server_maintenance)
                        is FeedNotice.FingridPaused -> notice.until
                            ?.let { stringResource(R.string.feed_fingrid_paused_until, it.helsinkiClock()) }
                            ?: stringResource(R.string.feed_fingrid_paused)
                        is FeedNotice.FingridDegraded ->
                            pluralStringResource(R.plurals.feed_fingrid_degraded, notice.staleDatasets, notice.staleDatasets)
                        FeedNotice.FingridOff -> stringResource(R.string.feed_fingrid_off)
                        FeedNotice.PricesFailing -> stringResource(R.string.feed_prices_failing)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
