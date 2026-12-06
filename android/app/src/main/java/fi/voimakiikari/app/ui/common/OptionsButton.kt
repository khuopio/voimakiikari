package fi.voimakiikari.app.ui.common

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import fi.voimakiikari.app.R

/** Opens the Options page; provided by the navigation, absent in previews and tests. */
val LocalOpenOptions = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The gear at the end of each screen's title row. */
@Composable
fun OptionsButton(modifier: Modifier = Modifier) {
    val open = LocalOpenOptions.current ?: return
    IconButton(onClick = open, modifier = modifier) {
        Icon(AppIcons.Settings, contentDescription = stringResource(R.string.options_title))
    }
}
