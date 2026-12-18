package fi.voimakiikari.server

/**
 * The server's version, such as `0.1.0+a1b2c3d (2026-12-18)`: the Gradle version, the last
 * commit that changed the server, and that commit's date. deploy.sh passes it to the image
 * build as VOIMAKIIKARI_VERSION; a build without it (CI, local runs) says `dev`.
 */
object Version {
    val current: String = fromEnv(System.getenv())

    internal fun fromEnv(env: Map<String, String>): String =
        env["VOIMAKIIKARI_VERSION"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= 64 } ?: "dev"
}
