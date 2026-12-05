package fi.voimakiikari.server

import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MutableClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
    fun advance(d: Duration) { now = now.plus(d) }
}

fun tempStore(): Store = Store(Files.createTempDirectory("vk").resolve("test.db").toString())

fun resource(name: String): String =
    requireNotNull(MutableClock::class.java.getResource("/$name")) { "missing test resource $name" }.readText()
