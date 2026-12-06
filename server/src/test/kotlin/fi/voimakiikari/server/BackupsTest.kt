package fi.voimakiikari.server

import java.nio.file.Files
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BackupsTest {
    @Test
    fun writesAReadableSnapshotAndKeepsTheNewestTwo() {
        val clock = MutableClock(Instant.parse("2026-12-05T02:00:00Z"))
        val store = tempStore().apply { upsertSamples(87, listOf(Point(clock.now, 1.0))) }
        val dir = Files.createTempDirectory("vk-backup").toFile()
        val backups = Backups(store, dir, clock, keep = 2, every = Duration.ofHours(23))

        val first = assertNotNull(backups.runIfDue())
        DriverManager.getConnection("jdbc:sqlite:${first.path}").use { c ->
            c.createStatement().executeQuery("SELECT COUNT(*) FROM samples").use { rs -> rs.next(); assertEquals(1, rs.getInt(1)) }
        }
        first.setLastModified(clock.now.toEpochMilli())
        assertNull(backups.runIfDue(), "not due again within a day")

        repeat(3) {
            clock.advance(Duration.ofDays(1))
            assertNotNull(backups.runIfDue()).setLastModified(clock.now.toEpochMilli())
        }
        assertEquals(2, backups.files().size)
        assertEquals("voimakiikari-20261208-0200.db", backups.files().first().name)
    }
}
