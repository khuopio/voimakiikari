package fi.voimakiikari.app.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The few navigation icons the app needs, built from Material Symbols path data
 * (Apache 2.0), so the app does not depend on the large icon libraries.
 */
object AppIcons {
    val Status: ImageVector = icon("Status", "M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z")
    val Transfers: ImageVector = icon("Transfers", "M6.99 11L3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-4-4v3H10v2h7v3l4-4z")
    val Production: ImageVector = icon("Production", "M7 2v11h3v9l7-12h-4l4-8z")
    val Consumption: ImageVector = icon("Consumption", "M16 7V3h-2v4h-4V3H8v4h-.01C6.9 6.99 6 7.89 6 8.98v5.52L9.5 18v3h5v-3l3.5-3.51v-5.5c0-1.1-.9-2-2-2z")
    val System: ImageVector = icon("System", "M3.5 18.49l6-6.01 4 4L22 6.92l-1.41-1.41-7.09 7.97-4-4L2 16.99z")
    val Market: ImageVector = icon("Market", "M16 6l2.29 2.29-4.88 4.88-4-4L2 16.59 3.41 18l6-6 4 4 6.3-6.29L22 12V6z")

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()
}
