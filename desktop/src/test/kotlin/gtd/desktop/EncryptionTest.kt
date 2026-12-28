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
