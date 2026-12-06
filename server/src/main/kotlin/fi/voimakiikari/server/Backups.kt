package fi.voimakiikari.server

import org.slf4j.LoggerFactory
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Keeps [keep] daily snapshots of the database in [dir], written with `VACUUM INTO`
 * so they are consistent while the server runs. They guard against a corrupted
 * database file; copy them off the host (or use Hetzner Backups) to guard against
 * losing the disk.
 */
class Backups(
    private val store: Store,
    private val dir: File,
    private val clock: Clock,
    private val keep: Int = 2,
    private val every: Duration = Duration.ofHours(23),
) {
    private val log = LoggerFactory.getLogger(Backups::class.java)

    fun files(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".db") }
            ?.sortedByDescending { it.name } ?: emptyList()

    /** Writes a snapshot if the newest one is older than [every]; returns the new file, if any. */
    fun runIfDue(): File? {
        val now = clock.instant()
        val newest = files().firstOrNull()
        if (newest != null && Duration.ofMillis(now.toEpochMilli() - newest.lastModified()) < every) return null
        dir.mkdirs()
        val name = PREFIX + STAMP.format(now) + ".db"
        val tmp = File(dir, "$name.tmp").apply { delete() }
        store.backupTo(tmp)
        val target = File(dir, name)
        target.delete()
        check(tmp.renameTo(target)) { "Could not rename $tmp to $target" }
        files().drop(keep).forEach { it.delete() }
        log.info("Database snapshot written: {} ({} kB)", target.name, target.length() / 1024)
        return target
    }

    companion object {
        private const val PREFIX = "voimakiikari-"
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ZoneOffset.UTC)
    }
}
