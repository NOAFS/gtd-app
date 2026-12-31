// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.core.Capture
import gtd.data.Copies
import gtd.data.Database
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class EncryptionTest {
    private val root = Files.createTempDirectory("gtd-encryption").toFile()
    private val folder = File(root, if (isWindows) "da ta%20&#" else "da ta%20?&#")
    private val key = ByteArray(32) { (it * 7).toByte() }
    private var time = 1_000L
    private val day = LocalDate(2026, 3, 11)

    @AfterTest fun clean() { root.deleteRecursively() }

    private fun Database.note(text: String) = write { put(Capture(text, "$text secreto", day)) }
    private fun Database.notes() = snapshot.captures.keys

    private fun copies() = Copies(EncryptedDriver(key), folder, EncryptedFiles.NAME) { time++ }
    private fun now() = copies().open("a")

    private fun filesThatSay(text: String) = folder.walk().filter { it.isFile && text in it.readText(Charsets.UTF_8) }.map { it.name }.toList()

    @Test
    fun `nothing can be read, neither the data, nor their log, nor any kind of copy`() {
        val copies = copies()
        copies.open("a").db.run {
            for (i in 0..45) {
                note("n$i")
                copies.makeDaily(this, day.plus(i, DateTimeUnit.DAY))
            }
            assertTrue(File(folder, "urdimbre.db-wal").length() > 0)
            for (text in listOf("secreto", "SQLite format 3")) assertEquals(emptyList(), filesThatSay(text), "while it is open")
            close()
        }
        assertEquals(setOf("copies", "urdimbre.db"), folder.list()!!.toSet())
        val files = File(folder, "copies").listFiles()!!
        assertEquals(9, files.size)
        assertEquals(1 to 1, files.count { it.name.startsWith("week-") } to files.count { it.name.startsWith("month-") })
        for (text in listOf("secreto", "SQLite format 3")) assertEquals(emptyList(), filesThatSay(text))
        for (file in files) Database(EncryptedDriver(key), file.path) { time++ }.run {
            assertTrue("n0" in notes())
            close()
        }
        assertTrue(EncryptedFiles.opens(folder, key))
    }

    @Test
    fun `the copies are good to go back to`() {
        val copies = copies()
        copies.open("a").db.run {
            note("uno")
            copies.makeDaily(this, day)
            note("dos")
            close()
        }
        RandomAccessFile(File(folder, "urdimbre.db"), "rw").use { f -> for (at in 4096L until f.length() step 512) { f.seek(at); f.write(ByteArray(300) { 0x5A }) } }
        now().run {
            assertEquals(day, recoveredFrom)
            assertEquals(setOf("uno"), db.notes())
            db.close()
        }
        now().run { assertNull(recoveredFrom); assertEquals(setOf("uno"), db.notes()); db.close() }
    }

    private val home get() = Home(File(root, "home"))
    private fun door() = DataKey(home) { FileKey(home, "data-system.key") }

    @Test
    fun `the key opens by itself, or only with the password`() {
        val key = door().openOrCreate()!!
        assertContentEquals(key, door().openOrCreate())
        assertFalse(door().asksForPassword)
        door().keep(key, "4821")
        assertTrue(door().asksForPassword)
        for (wrong in listOf(null, "", "4822")) assertNull(door().open(wrong))
        assertContentEquals(key, door().open("4821"))
        // An accent can come together with its letter or after it.
        door().keep(key, "\u00F1and\u00FA")
        assertContentEquals(key, door().open("n\u0303andu\u0301"))
        assertNull(door().open("4821"))
        // Who has the file of the system but not the password, or the other way round, opens nothing.
        val system = home.file("data-system.key").readBytes()
        home.file("data-system.key").delete()
        assertFailsWith<KeyLost> { door().open("ñandú") }
        home.write("data-system.key", system)
        door().keep(key, null)
        assertContentEquals(key, door().openOrCreate())
    }

    @Test
    fun `the password can be enough, and then the system keeps nothing`() {
        val key = door().openOrCreate()!!
        door().keep(key, "4821")
        door().keep(key, "seis palabras", alone = true)
        assertTrue(door().isPasswordAlone && door().asksForPassword && door().hasPaper)
        assertFalse(home.file("data-system.key").exists())
        assertContentEquals(key, door().open("seis palabras"))
        for (wrong in listOf(null, "", "4821")) assertNull(door().open(wrong))
        // Another password goes on being enough.
        door().keep(key, "otras palabras")
        assertTrue(door().isPasswordAlone)
        assertContentEquals(key, door().open("otras palabras"))
        // The file cannot be made to look as if the system did not count.
        door().keep(key, "4821", alone = false)
        assertFalse(door().isPasswordAlone)
        assertContentEquals(key, door().open("4821"))
        val file = home.file("data.key")
        val good = file.readBytes()
        file.writeText(file.readText().replace("\"version\":\"1\"", "\"version\":\"2\""))
        assertNull(door().open("4821"))
        file.writeBytes(good)
        // Without a password, the system has to keep the key again.
        door().keep(key, "seis palabras", alone = true)
        door().keep(key, null)
        assertFalse(door().isPasswordAlone)
        assertContentEquals(key, door().openOrCreate())
    }

    private fun renewal() = Renewal(home, door())

    /** Data with a copy, a damaged copy, what was put aside and the secrets. Gives their key. */
    private fun fill(password: String?, alone: Boolean = false): ByteArray {
        val key = door().openOrCreate()!!
        door().keep(key, password, alone)
        val copies = Copies(EncryptedDriver(key), home.data, EncryptedFiles.NAME) { time++ }
        copies.open("a").db.run {
            note("uno")
            copies.makeDaily(this, day)
            note("dos")
            close()
        }
        File(home.data, "copies/2026-03-01.db").writeBytes(ByteArray(8192) { 0x5A })
        File(home.data, "damaged-1").mkdirs()
        File(home.data, "damaged-1/urdimbre.db").writeText("lo de antes")
        DesktopSecrets(home, DerivedKey(key)).run { save("contraseña"); connecting.save("a medias") }
        return key
    }

    private fun assertEverythingIsIn(key: ByteArray) {
        for ((name, notes) in listOf("urdimbre.db" to setOf("uno", "dos"), "copies/$day.db" to setOf("uno"))) {
            Database(EncryptedDriver(key), File(home.data, name).path) { time++ }.run { assertEquals(notes, notes(), name); close() }
        }
        assertEquals("lo de antes", File(home.data, "damaged-1/urdimbre.db").readText())
        assertTrue(File(home.data, "copies/2026-03-01.db").exists())
        DesktopSecrets(home, DerivedKey(key)).run { assertEquals("contraseña" to "a medias", load() to connecting.load()) }
        assertFalse(home.file("renewing").exists())
    }

    @Test
    fun `without a recovery key, the one on paper opens nothing any more`() {
        for ((password, alone) in listOf(null to false, "4821" to false, "seis palabras" to true)) {
            val old = fill(password, alone)
            assertTrue(EncryptedFiles.opens(home.data, old))
            assertFailsWith<IllegalStateException> { renewal().renew(old, "otra") }
            assertEverythingIsIn(old)
            val new = renewal().renew(old, password)
            assertNotEquals(old.toList(), new.toList())
            assertFalse(EncryptedFiles.opens(home.data, old))
            assertFalse(door().hasPaper)
            assertEquals((password != null) to alone, door().asksForPassword to door().isPasswordAlone)
            assertContentEquals(new, door().open(password))
            assertEverythingIsIn(new)
            // Another password does not bring it back, and wanting it again does.
            door().keep(new, "4822", alone = false)
            assertFalse(door().hasPaper)
            door().keep(new, "4822", hasPaper = true)
            assertTrue(door().hasPaper)
            root.listFiles()!!.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun `cut off at any moment, everything is there with one key or the other`() {
        val old = fill("4821")
        val before = File(root, "before").also { home.folder.copyRecursively(it) }
        // Before it is ready, whatever there is of it goes away.
        for (left in listOf("data/urdimbre.db", "sync.secret", "data.key")) {
            File(home.folder, "renewing/$left").run { parentFile.mkdirs(); writeText("a medias") }
            renewal().finish()
            assertEverythingIsIn(old)
        }
        val new = renewal().renew(old, "4821")
        val after = File(root, "after").also { home.folder.copyRecursively(it) }
        val names = listOf("sync.secret", "connecting.secret", "data.key", "data")
        // Afterwards, each of the moves that may have been the last one.
        for (moves in 0..names.size * 2) {
            home.folder.deleteRecursively()
            before.copyRecursively(home.folder)
            val folder = File(home.folder, "renewing").apply { mkdirs() }
            for (name in names) File(after, name).copyRecursively(File(folder, name))
            // What could not be encrypted again is not in the new folder.
            File(folder, "data/damaged-1").deleteRecursively()
            File(folder, "data/copies/2026-03-01.db").delete()
            File(folder, "ready").createNewFile()
            for (move in 0 until moves) {
                val name = names[move / 2]
                val (from, to) = if (move % 2 == 0) home.file(name) to File(folder, "old-$name") else File(folder, name) to home.file(name)
                assertTrue(from.renameTo(to))
            }
            renewal().finish()
            assertContentEquals(new, door().open("4821"), "$moves")
            assertEverythingIsIn(new)
        }
    }

    @Test
    fun `if the data cannot be encrypted again, nothing changes`() {
        val old = fill(null)
        val file = File(home.data, "urdimbre.db")
        val good = file.readBytes()
        RandomAccessFile(file, "rw").use { it.seek(file.length() - 2000); it.write(ByteArray(300) { 0x5A }) }
        assertFailsWith<Exception> { renewal().renew(old, null) }
        assertTrue(door().hasPaper)
        file.writeBytes(good)
        assertEverythingIsIn(old)
    }

    @Test
    fun `the program goes on with the new key`() {
        val old = Program(home)
        old.store.db.note("antes")
        val new = assertNotNull(old.renewKey(Renewal(home, DataKey(home)), null))
        assertNotEquals(old.key.toList(), new.toList())
        Program(home, key = new).run {
            assertEquals(setOf("antes"), store.db.notes())
            close()
        }
        assertContentEquals(new, DataKey(home).openOrCreate())
        DataKey(home).forget()
        assertFailsWith<IllegalStateException> { DesktopSecrets(home, DerivedKey(new)).run { close(); save("algo") } }
    }

    @Test
    fun `a key that is lost is never replaced by itself`() {
        door().openOrCreate()
        now().db.close()
        home.data.mkdirs()
        File(folder, EncryptedFiles.NAME).copyTo(File(home.data, EncryptedFiles.NAME))
        for (gone in listOf("data-system.key", "data.key")) {
            home.file(gone).delete()
            assertFailsWith<KeyLost> { door().openOrCreate() }
        }
        // With what was written on paper it goes on.
        assertFalse(EncryptedFiles.opens(home.data, ByteArray(32)))
        assertTrue(EncryptedFiles.opens(home.data, key))
        door().keep(DataKey.fromPaper(DataKey.toPaper(key))!!, null)
        assertContentEquals(key, door().openOrCreate())
        val aside = door().startAgain()
        assertTrue(File(aside, "data/${EncryptedFiles.NAME}").exists() && File(aside, "data.key").exists())
        assertNotEquals(key.toList(), door().openOrCreate()!!.toList())
    }

    @Test
    fun `the key on paper can be written with small letters and without lines, but not with a slip`() {
        val paper = DataKey.toPaper(key)
        assertEquals(14, paper.split('-').size)
        assertContentEquals(key, DataKey.fromPaper(paper.lowercase().replace("-", " ").replace('0', 'o')))
        assertNull(DataKey.fromPaper(paper.replaceFirst(paper[3], if (paper[3] == 'Z') 'Y' else 'Z')))
        assertNull(DataKey.fromPaper(paper.dropLast(1)))
        assertNull(DataKey.fromPaper(""))
    }

    @Test
    fun `the secrets of the server go with the key of the data`() {
        DesktopSecrets(home, DerivedKey(key)).run { save("contraseña"); connecting.save("a medias") }
        DesktopSecrets(home, DerivedKey(key)).run { assertEquals("contraseña" to "a medias", load() to connecting.load()) }
        assertFailsWith<gtd.sync.UnreadableSecrets> { DesktopSecrets(home, DerivedKey(ByteArray(32))).load() }
    }
}
