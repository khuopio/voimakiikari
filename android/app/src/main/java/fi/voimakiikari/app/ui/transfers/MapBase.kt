package fi.voimakiikari.app.ui.transfers

import android.content.Context
import kotlin.math.cos

/**
 * Outline map of Finland and its neighbours, from Natural Earth (public domain), built by
 * android/tools/make_map.py into assets/map_base.txt.
 */
class MapShape(val kind: String, val lon: FloatArray, val lat: FloatArray)

object MapBase {
    @Volatile private var cached: List<MapShape>? = null

    fun load(context: Context): List<MapShape> = cached ?: synchronized(this) {
        cached ?: parse(context.applicationContext.assets.open("map_base.txt").bufferedReader().readLines())
            .also { cached = it }
    }

    internal fun parse(lines: List<String>): List<MapShape> = lines.mapNotNull { line ->
        val parts = line.trim().split(' ')
        if (parts.size < 4) return@mapNotNull null
        val points = parts.drop(1)
        val lon = FloatArray(points.size)
        val lat = FloatArray(points.size)
        points.forEachIndexed { i, p ->
            val comma = p.indexOf(',')
            lon[i] = p.substring(0, comma).toInt() / 100f
            lat[i] = p.substring(comma + 1).toInt() / 100f
        }
        MapShape(parts[0], lon, lat)
    }
}

/**
 * Equirectangular projection centred on Finland: longitudes are shrunk by cos(64°) so shapes
 * look right at Finnish latitudes.
 */
object MapProjection {
    const val LON_MIN = 15.5
    const val LON_MAX = 32.5
    const val LAT_MIN = 58.5
    const val LAT_MAX = 70.3
    private val K = cos(Math.toRadians(64.0))

    /** Width divided by height. */
    val aspect: Float = ((LON_MAX - LON_MIN) * K / (LAT_MAX - LAT_MIN)).toFloat()

    fun x(lon: Double, width: Float): Float = ((lon - LON_MIN) / (LON_MAX - LON_MIN) * width).toFloat()
    fun y(lat: Double, height: Float): Float = ((LAT_MAX - lat) / (LAT_MAX - LAT_MIN) * height).toFloat()
}

/**
 * Where each interconnector is drawn. [from] is the Finnish end (Åland for the Åland cable),
 * [to] the neighbour's, so a positive flow points from [from] to [to]. [label] is where the
 * value chip sits, clear of the other chips. Coordinates are (longitude, latitude).
 */
class LinkGeo(val from: Pair<Double, Double>, val to: Pair<Double, Double>, val label: Pair<Double, Double>)

val LinkGeography: Map<String, LinkGeo> = mapOf(
    // 400 kV lines across the Tornio river, Keminmaa/Petäjäskoski to Svartbyn/Letsi.
    "SE1" to LinkGeo(from = 24.6 to 65.95, to = 22.3 to 66.1, label = 19.4 to 67.4),
    // Fenno-Skan 1 and 2, Rauma to Dannebo/Finnböle across the Bothnian Sea.
    "SE3" to LinkGeo(from = 21.45 to 61.13, to = 18.35 to 60.45, label = 17.6 to 62.5),
    // Åland's cable to Sweden.
    "AX_SE" to LinkGeo(from = 19.9 to 60.2, to = 18.75 to 60.05, label = 17.5 to 59.2),
    // EstLink 1 and 2, Espoo/Anttila to Harku/Püssi across the Gulf of Finland.
    "EE" to LinkGeo(from = 25.0 to 60.3, to = 25.6 to 59.45, label = 29.0 to 59.1),
    // 220 kV line Ivalo to Varangerbotn.
    "NO" to LinkGeo(from = 27.5 to 68.7, to = 28.6 to 69.95, label = 24.4 to 69.8),
    // Back-to-back DC station at Vyborg, not in use.
    "RU" to LinkGeo(from = 28.3 to 60.75, to = 29.6 to 60.85, label = 31.0 to 61.7),
)
