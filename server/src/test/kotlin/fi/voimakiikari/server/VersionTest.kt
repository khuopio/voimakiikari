package fi.voimakiikari.server

import kotlin.test.Test
import kotlin.test.assertEquals

class VersionTest {
    @Test
    fun readsTheVersionFromTheEnvironment() {
        assertEquals("0.1.0+a1b2c3d (2026-12-18)", Version.fromEnv(mapOf("VOIMAKIIKARI_VERSION" to " 0.1.0+a1b2c3d (2026-12-18) ")))
    }

    @Test
    fun isDevWithoutIt() {
        assertEquals("dev", Version.fromEnv(emptyMap()))
        assertEquals("dev", Version.fromEnv(mapOf("VOIMAKIIKARI_VERSION" to "  ")))
    }
}
