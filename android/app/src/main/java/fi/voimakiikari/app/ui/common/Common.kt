package fi.voimakiikari.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fi.voimakiikari.app.R
import fi.voimakiikari.registry.Border
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Fingrid data is in UTC; the app shows Finnish time. */
val HelsinkiZone: ZoneId = ZoneId.of("Europe/Helsinki")

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun Instant.helsinkiClock(): String = clockFormat.format(atZone(HelsinkiZone))

private val dateClockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M. HH:mm")

/** "6.12. 18:45" in Finnish time, for chart tooltips that may span several days. */
fun Instant.helsinkiDateClock(): String = dateClockFormat.format(atZone(HelsinkiZone))

@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

@Composable
@ReadOnlyComposable
fun Border.localName(): String = if (currentLocale().language == "fi") nameFi else nameEn

@Composable
@ReadOnlyComposable
fun formatMw(value: Double): String = NumberFormat.getIntegerInstance(currentLocale()).format(Math.round(value))

/** Attribution required by Fingrid's CC BY 4.0 licence, shown on every data screen. */
@Composable
fun SourceFooter(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.source_fingrid),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
    )
}

@Composable
fun PlaceholderScreen(titleRes: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(titleRes), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.coming_soon),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        SourceFooter(Modifier.padding(top = 24.dp))
    }
}
