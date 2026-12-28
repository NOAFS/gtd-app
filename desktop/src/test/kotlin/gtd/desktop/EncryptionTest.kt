// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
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

    /** As a version without encryption. */
    private fun before() = Copies(BundledSQLiteDriver(), folder, { time++ })
    private fun now(key: ByteArray = this.key) = EncryptedFiles(folder, key) { time++ }.open("a")

    /** Two notes, one of them also in a daily copy. Gives the name of the device. */
    private fun oldData(): String {
        val copies = before()
        return copies.open("a").db.run {
            note("uno")
            copies.makeDaily(this, day)
            note("dos")
            setLocal("look", "DARK")
            close()
            device
        }
    }

    /** Also the weekly and the monthly ones, which are daily ones with another name. */
    @Test
    fun `every kind of copy is encrypted, and goes on being good`() {
        oldData()
        val copies = File(folder, "copies")
        for (name in listOf("week-2026-03-02.db", "month-2026-02-01.db")) File(copies, "$day.db").copyTo(File(copies, name))
        File(copies, "unfinished").writeText("SQLite format 3\u0000 uno secreto")
        assertEquals(5, filesThatSay("secreto").size)
        now().db.close()
        assertEquals(emptyList(), filesThatSay("secreto"))
        assertEquals(setOf("$day.db", "week-2026-03-02.db", "month-2026-02-01.db"), copies.list()!!.toSet())
        for (copy in copies.listFiles()!!) Database(EncryptedDriver(key), copy.path) { time++ }.run {
            assertEquals(setOf("uno"), notes())
            close()
        }
        // Those made from now on are encrypted too, whatever their name ends up being.
        val files = EncryptedFiles(folder, key) { time++ }
        files.open("a").db.run {
            for (i in 1..45) {
                note("n$i")
                files.copies.makeDaily(this, day.plus(i, DateTimeUnit.DAY))
            }
            close()
        }
        assertEquals(9, copies.list()!!.size)
        assertEquals(emptyList(), filesThatSay("secreto"))
        assertTrue(EncryptedFiles.opens(folder, key))
    }

    private fun filesThatSay(text: String) = folder.walk().filter { it.isFile && text in it.readText(Charsets.UTF_8) }.map { it.name }.toList()

    @Test
    fun `what was not encrypted is encrypted, and nothing is lost`() {
        val device = oldData()
        assertEquals(setOf("gtd.db", "$day.db"), filesThatSay("secreto").toSet())
        now().run {
            assertNull(recoveredFrom)
            assertEquals(setOf("uno", "dos"), db.notes())
            assertEquals("DARK", db.local("look"))
            assertEquals(device, db.device)
            db.note("tres")
            assertEquals(emptyList(), filesThatSay("secreto"), "while it is open, with its log")
            assertEquals(emptyList(), filesThatSay("SQLite format 3").filter { it != "gtd.db" })
            db.close()
        }
        now().db.run {
            assertEquals(setOf("uno", "dos", "tres"), notes())
            close()
        }
        // An earlier version stops, without starting anew nor touching anything.
        assertTrue("newer version" in assertFailsWith<IllegalStateException> { before().open("a") }.message!!)
        now().db.run {
            assertEquals(setOf("uno", "dos", "tres"), notes())
            close()
        }
        assertEquals(setOf("copies", "gtd.db", "urdimbre.db"), folder.list()!!.toSet())
    }

    @Test
    fun `an earlier version also stops where there has never been anything without encryption`() {
        now().db.run { note("uno"); close() }
        assertFailsWith<IllegalStateException> { before().open("a") }
        now().db.run { assertEquals(setOf("uno"), notes()); close() }
    }

    @Test
    fun `the copies are good to go back to, also those from before`() {
        oldData()
        now().db.close()
        RandomAccessFile(File(folder, "urdimbre.db"), "rw").use { f -> for (at in 4096L until f.length() step 512) { f.seek(at); f.write(ByteArray(300) { 0x5A }) } }
        now().run {
            assertEquals(day, recoveredFrom)
            assertEquals(setOf("uno"), db.notes())
            db.close()
        }
    }

    @Test
    fun `old data that were damaged go on from their copy`() {
        oldData()
        File(folder, "gtd.db").writeText("This is not a database. ".repeat(500))
        now().run {
            assertEquals(day, recoveredFrom)
            assertEquals(setOf("uno"), db.notes())
            db.close()
        }
        now().run { assertNull(recoveredFrom); assertEquals(setOf("uno"), db.notes()); db.close() }
    }

    @Test
    fun `an old file that is put back is used, and what there was stays aside`() {
        oldData()
        val backup = File(root, "backup.db")
        File(folder, "gtd.db").copyTo(backup)
        now().db.run { note("tres"); close() }
        backup.copyTo(File(folder, "gtd.db"), overwrite = true)
        now().db.run { assertEquals(setOf("uno", "dos"), notes()); close() }
        val aside = folder.listFiles()!!.single { it.name.startsWith("replaced-") }
        EncryptedDriver(key).open(File(aside, "urdimbre.db").path).close()
    }

    /** The program can be closed, or the light go, at any moment of the change. */
    @Test
    fun `being killed at any moment of the change loses nothing`() {
        val all = (1..400).map { "n$it" }.toSet()
        val copies = before()
        copies.open("a").db.run {
            write { for (id in all) put(Capture(id, "$id secreto", day)) }
            copies.makeDaily(this, day)
            close()
        }
        val original = File(root, "original")
        folder.copyRecursively(original)
        fun child() = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), ChangingProgram::class.java.name, folder.path,
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        fun has(name: String) = File(folder, name).exists()
        val stages = mapOf(
            "opening the old file" to { has("gtd.db-wal") },
            "writing the new one" to { has("unfinished.db") },
            "it has its name" to { has("urdimbre.db") },
            "emptying the old one" to { has("urdimbre.db") && File(folder, "gtd.db-wal").length() > 0 },
            "it is empty" to { has("urdimbre.db") && File(folder, "gtd.db").length() < 10_000 },
            "encrypting the copy" to { File(folder, "gtd.db").length() < 10_000 && has("unfinished.db") },
            "with everything" to { has("urdimbre.db-wal") },
        )
        for ((name, isReached) in stages) for (later in 0L..4 step 2) {
            val end = System.nanoTime() + 20_000_000_000
            do {
                folder.deleteRecursively()
                original.copyRecursively(folder)
                val seen = child().run {
                    inputStream.read()
                    var seen = isReached()
                    // Some moments are so short that a busy computer can miss them: then, once more.
                    while (!seen && !has("urdimbre.db-wal")) {
                        check(System.nanoTime() < end) { "It never gets to: $name" }
                        seen = isReached()
                    }
                    if (seen) Thread.sleep(later)
                    destroyForcibly().waitFor()
                    seen
                }
                check(seen || System.nanoTime() < end) { "It never gets to: $name" }
            } while (!seen)
            val moment = "$name + $later ms: ${folder.list()!!.sorted()}, readable: ${filesThatSay("secreto")}"
            println("cut $moment")
            now(ByteArray(32)).run {
                assertNull(recoveredFrom, moment)
                assertEquals(all, db.notes(), moment)
                db.close()
            }
            assertEquals(emptyList(), filesThatSay("secreto"), moment)
            assertFalse(has("unfinished.db"), moment)
        }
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
        val old = DesktopSecrets(home, FileKey(home))
        old.save("contraseña")
        old.connecting.save("a medias")
        val new = DesktopSecrets(home, DerivedKey(key))
        new.adopt(DesktopSecrets(home, FileKey(home)))
        assertEquals("contraseña" to "a medias", new.load() to new.connecting.load())
        assertFalse(home.file("sync.key").exists())
        assertNotNull(DesktopSecrets(home, DerivedKey(key)).load())
        assertFailsWith<gtd.sync.UnreadableSecrets> { DesktopSecrets(home, DerivedKey(ByteArray(32))).load() }
    }
}

/** Opens old data for the first time, until it is killed. */
object ChangingProgram {
    @JvmStatic
    fun main(arguments: Array<String>) {
        EncryptedDriver(null).open(File(arguments[0], "../warm.db").path).close()
        print("x")
        System.out.flush()
        EncryptedFiles(File(arguments[0]), ByteArray(32)).open("a").db.close()
        Thread.sleep(60_000)
    }
}
