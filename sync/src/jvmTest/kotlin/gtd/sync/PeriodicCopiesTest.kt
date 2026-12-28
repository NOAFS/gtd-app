// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.File
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone

private const val DAY = 24 * 60 * 60 * 1000L

/** The copies that go out of the app without asking for the password. */
class PeriodicCopiesTest {
    private val world = World()
    private val log = MemoryLog(world.newDevice(), world::newDevice)
    private val onServer = MemoryFolder { world.time }
    private val card = MemoryFolder { world.time }
    private var account: CopyServer? = CopyServer("ana https://x/", "Urdimbre") { onServer.at(it) }
    private var isCardIn = true
    private var made = 0
    private val sync = Sync(log, MemorySecrets(), world.crypto, { error("Not needed") }, { world.time })
    private val memory = object : PeriodicCopies.Memory {
        override var text: String? = null
    }

    init {
        world.time = Instant.parse("2026-12-28T16:09:00Z").toEpochMilli()
    }

    private fun copies() = PeriodicCopies(
        memory, { account }, { if (isCardIn) card.at("Tarjeta") else throw SyncException(Problem.AccessDenied) }, sync::lockForCopies,
        { made++; sync.writeCopyFor(it) }, world.crypto::randomSuffix, { world.time }, { TimeZone.UTC },
    )

    private val onCard = CopyPlan(CopyPlace.Device("card", "Copias"), CopyRate.WEEKLY, kept = 2)
    private val there = CopyPlan(CopyPlace.Server("Copias"), CopyRate.DAILY, kept = 3)
    private fun MemoryFolder.names() = files.keys.map { it.substringAfterLast('/') }

    private fun restored(bytes: ByteArray, password: String): List<String> {
        val new = MemoryLog("n1") { "n2" }
        val result = Sync(new, MemorySecrets(), world.crypto, { error("Not needed") }).readCopy(password, bytes)
        assertNull(result.problem)
        return new.texts()
    }

    @Test
    fun `it is off until it is turned on`() {
        log.write("a")
        assertNull(copies().update())
        assertNull(copies().copyNow())
        assertEquals(PeriodicCopies.Status(), copies().status)
        assertEquals(0, made)
    }

    @Test
    fun `one is made at once and then each week, and the password opens them`() {
        log.write("a")
        assertNull(copies().turnOn(onCard, "clave de la copia"))
        assertTrue(Regex("""urdimbre-2026-12-28-1609-[a-z0-9]{6}\.urdimbre""").matches(card.names().single()), "${card.names()}")
        assertEquals(PeriodicCopies.Status(onCard, world.time), copies().status)
        log.write("b")
        world.time += 6 * DAY
        copies().update()
        assertEquals(1, card.files.size)
        world.time += DAY
        copies().update()
        assertEquals(2, card.files.size)
        val (first, second) = card.files.values.map { it.bytes }
        assertEquals(listOf("a"), restored(first, "clave de la copia"))
        assertEquals(listOf("a", "b"), restored(second, "clave de la copia"))
        assertEquals(Problem.WrongPassword, sync.readCopy("otra", second).problem)
        // What the app remembers does not open them.
        assertFalse("SECRET" in memory.text!! || "clave de la copia" in memory.text!!)
    }

    @Test
    fun `only its own oldest ones are deleted`() {
        log.write("a")
        card.makeFolder("Tarjeta")
        card.create("Tarjeta/foto.jpg", ByteArray(3))
        card.create("Tarjeta/urdimbre-2020-01-01-0000-aaaaaa.urdimbre", ByteArray(3))
        copies().turnOn(onCard, "clave de la copia")
        val first = card.names().single { "2026" in it }
        repeat(2) { world.time += 7 * DAY; copies().update() }
        assertEquals(4, card.files.size)
        assertFalse(first in card.names())
        assertTrue("foto.jpg" in card.names() && "urdimbre-2020-01-01-0000-aaaaaa.urdimbre" in card.names())
        copies().change(onCard.copy(kept = 1))
        world.time += 7 * DAY
        copies().update()
        assertEquals(3, card.files.size)
    }

    @Test
    fun `another place or no copies at all leave those already made`() {
        log.write("a")
        copies().turnOn(onCard, "clave de la copia")
        assertNull(copies().change(there))
        assertEquals(1, card.files.size)
        assertEquals("Copias/", onServer.files.keys.single().substringBefore("urdimbre"))
        // The password is still the same.
        assertEquals(listOf("a"), restored(onServer.files.values.single().bytes, "clave de la copia"))
        copies().stop()
        world.time += 40 * DAY
        copies().update()
        assertEquals(1 to 1, card.files.size to onServer.files.size)
    }

    @Test
    fun `another password is for the copies to come`() {
        log.write("a")
        copies().turnOn(onCard, "la primera clave")
        world.time += DAY
        copies().turnOn(onCard, "la segunda clave")
        val (first, second) = card.files.values.map { it.bytes }
        assertEquals(listOf("a"), restored(first, "la primera clave"))
        assertEquals(listOf("a"), restored(second, "la segunda clave"))
    }

    @Test
    fun `a failure is said and tried again later`() {
        log.write("a")
        copies().turnOn(onCard, "clave de la copia")
        isCardIn = false
        world.time += 7 * DAY
        made = 0
        assertEquals(Problem.AccessDenied, copies().update())
        assertEquals(0, made, "Nothing is worked out if there is nowhere to leave it")
        assertFalse(copies().status.isLate)
        isCardIn = true
        world.time += 60_000
        assertEquals(Problem.AccessDenied, copies().update())
        assertEquals(0, made)
        world.time += 60 * 60_000
        assertNull(copies().update())
        assertNull(copies().status.problem)
        isCardIn = false
        world.time += 10 * DAY
        copies().update()
        assertTrue(copies().status.isLate)
    }

    @Test
    fun `nothing goes to a server that nobody accepted`() {
        log.write("a")
        copies().turnOn(there, "clave de la copia")
        world.time += DAY
        account = CopyServer("luis https://y/", "Urdimbre") { error("It is another one") }
        assertEquals(Problem.NothingToJoin, copies().update())
        account = null
        assertEquals(Problem.NothingToJoin, copies().copyNow())
        assertEquals(there, copies().status.plan)
        account = CopyServer("ana https://x/", "Urdimbre") { onServer.at(it) }
        assertEquals(Problem.NotWebDav, copies().change(there.copy(place = CopyPlace.Server("Urdimbre/copias"))))
        assertNull(copies().copyNow())
        assertEquals(2, onServer.files.size)
    }

    /** Wherever it is cut, the next one leaves only whole copies, and never fewer than there were. */
    @Test
    fun `being cut off leaves nothing by half`() {
        log.write("a")
        copies().turnOn(there.copy(kept = 1), "clave de la copia")
        var cut = 0
        while (true) {
            world.time += DAY
            onServer.failAfter = cut
            val problem = copies().update()
            onServer.failAfter = Int.MAX_VALUE
            assertTrue(onServer.files.isNotEmpty())
            if (problem == null) break
            assertNull(copies().copyNow(), "cut $cut")
            assertEquals(1, onServer.files.size, "cut $cut")
            assertEquals(listOf("a"), restored(onServer.files.values.single().bytes, "clave de la copia"))
            cut++
        }
        assertTrue(cut >= 4)
    }

    @Test
    fun `without anything to copy there is no copy`() {
        assertNull(copies().turnOn(onCard, "clave de la copia"))
        assertEquals(0, card.files.size)
        assertNull(copies().status.last)
        log.write("a")
        copies().update()
        assertEquals(1, card.files.size)
    }

    @Test
    fun `what is not a copy is rejected`() {
        log.write("a")
        val key = sync.lockForCopies("clave de la copia")
        val good = assertNotNull(sync.writeCopyFor(key))
        for (bad in listOf(good.copyOf(good.size / 2), good.copyOf(40), "PK".toByteArray(), "PK\u0003\u0004 and more".toByteArray(), good.copyOf().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() })) {
            assertEquals(Problem.Damaged(1), sync.readCopy("clave de la copia", bad).problem)
        }
    }

    /** What docs/sync.md says: without this app. */
    @Test
    fun `the age command opens the copy`() {
        if (runCatching { ProcessBuilder("age", "--version").start().waitFor() }.getOrNull() != 0) return
        log.write("hola")
        val key = world.crypto.newKey()
        val bytes = assertNotNull(sync.writeCopyFor(CopyLock(world.crypto.publicHalf(key), kotlin.io.encoding.Base64.encode(world.crypto.lockKey(key, "x")))))
        val folder = kotlin.io.path.createTempDirectory().toFile()
        try {
            val zip = File(folder, "c.zip").apply { writeBytes(bytes) }
            val data = File(folder, "copy.age")
            ZipFile(zip).use { file ->
                assertEquals(setOf("key.age", "copy.age"), file.entries().asSequence().map { it.name }.toSet())
                data.writeBytes(file.getInputStream(file.getEntry("copy.age")).readBytes())
            }
            val keyFile = File(folder, "key.txt").apply { writeText("$key\n") }
            val process = ProcessBuilder("age", "-d", "-i", keyFile.path, data.path).start()
            assertTrue("hola" in GZIPInputStream(process.inputStream).reader().readText())
        } finally {
            folder.deleteRecursively()
        }
    }
}
