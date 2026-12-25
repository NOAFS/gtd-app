// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.DaySharing
import gtd.core.Entity
import gtd.core.Period
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Routine
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class SharedDaysTest {
    /** Everything in the server, by its whole path. */
    private val files = sortedMapOf<String, String>()
    private val folders = HashSet<String>()
    private var writes = 0
    private var failAfter = Int.MAX_VALUE
    /** The server does it, but its answer is lost: of the upload, or of giving the file its name. */
    private var isAnswerLost = false
    private var isNameLost = false

    private inner class Folder(private val root: String) : RemoteFolder {
        private fun call() {
            if (failAfter-- <= 0) throw SyncException(Problem.Offline)
        }
        override val serverTime = null
        override fun list(path: String): List<RemoteFile>? = error("Not needed")
        override fun get(path: String): ByteArray? = error("Not needed")
        override fun create(path: String, bytes: ByteArray): Boolean = error("Not needed")
        override fun replace(path: String, bytes: ByteArray) {
            call()
            check(root in folders)
            if (isNameLost) {
                files["$root/$path.tmp"] = bytes.decodeToString()
                throw SyncException(Problem.Offline)
            }
            files["$root/$path"] = bytes.decodeToString()
            writes++
            if (isAnswerLost) throw SyncException(Problem.Offline)
        }
        override fun delete(path: String) { call(); files -= "$root/$path" }
        override fun makeFolder(path: String) { call(); folders += root }
        override fun deleteIfEmpty() { call(); if (files.keys.none { it.startsWith("$root/") }) folders -= root }
    }

    private val day = LocalDate(2026, 12, 23)
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val db = Database(BundledSQLiteDriver(), ":memory:") { now.toEpochMilli() }
    private var account: Account? = Account("https://x/dav/", "ana", "p", "Datos/Urdimbre")
    private val days = newDays()

    private fun newDays() = SharedDays(db, { account }, { ZoneId.of("UTC") }) { Folder(it.folder) }
    private fun save(vararg entities: Entity) = db.write { entities.forEach(::put) }
    private fun done(on: LocalDate, note: String = "") =
        db.write { add(Record(Database.newId(), "a", RecordType.DONE, on, 0, on, note = note)) }
    private fun names() = files.keys.map { it.removeSuffix(".json") }

    init {
        save(Action("a", "Leer", LocalDate(2026, 12, 1), routine = mapOf(LocalDate(2026, 12, 1) to Routine(Cadence.Every(1, Period.DAY, LocalDate(2026, 12, 1))))))
    }

    @Test
    fun `nothing leaves until the person turns it on`() {
        assertNull(days.update())
        assertNull(days.writtenAt)
        assertTrue(files.isEmpty() && folders.isEmpty())
        assertNull(days.share(DaySharing(), "/Urdimbre-días/"))
        assertEquals("Urdimbre-días", days.folder)
        assertEquals((16..23).map { "Urdimbre-días/2026-12-$it" }, names())
        assertTrue("\"complete\": false" in files.values.last())
    }

    @Test
    fun `only the days that changed are written again`() {
        days.share(DaySharing(), "d")
        val first = now
        now += Duration.ofMinutes(5)
        writes = 0
        days.update()
        assertEquals(0 to first.toEpochMilli(), writes to days.writtenAt)
        done(LocalDate(2026, 12, 21))
        newDays().update()
        assertEquals(1 to now.toEpochMilli(), writes to days.writtenAt)
        assertTrue("\"done\"" in files.getValue("d/2026-12-21.json"))
    }

    @Test
    fun `old files go away`() {
        days.share(DaySharing(), "d")
        now += Duration.ofDays(31)
        days.update()
        assertEquals((16..23).map { "d/2027-01-$it" }, names())
    }

    @Test
    fun `what stops being shared does not stay in older files`() {
        done(LocalDate(2026, 12, 16), "secreto")
        days.share(DaySharing(withNotes = true), "d")
        now += Duration.ofDays(3)
        days.update()
        assertEquals(11, files.size)
        assertTrue(files.values.any { "secreto" in it })
        assertNull(days.share(DaySharing(), "d"))
        assertTrue(files.values.none { "secreto" in it })
        assertEquals(8, files.size)
    }

    @Test
    fun `changing the folder or stopping leaves nothing behind but what is not ours`() {
        days.share(DaySharing(), "d")
        files["d/mine.txt"] = "x"
        assertNull(days.share(DaySharing(), "e/f"))
        assertEquals(listOf("d/mine.txt"), files.keys.filter { it.startsWith("d/") })
        assertEquals(8, files.keys.count { it.startsWith("e/f/") })
        assertNull(days.stop())
        assertEquals(setOf("d/mine.txt"), files.keys.toSet())
        assertEquals(setOf("d"), folders)
        assertNull(days.sharing)
    }

    @Test
    fun `a cut leaves it as it was and the next time finishes it`() {
        failAfter = 4
        assertEquals(Problem.Offline, days.share(DaySharing(), "d"))
        assertEquals(Problem.Offline, days.problem)
        assertEquals(3, files.size)
        failAfter = Int.MAX_VALUE
        writes = 0
        assertNull(days.update())
        assertNull(days.problem)
        assertEquals(5, writes)
        failAfter = 3
        assertEquals(Problem.Offline, days.stop())
        assertNotNull(days.sharing)
        failAfter = Int.MAX_VALUE
        assertNull(days.stop())
        assertTrue(files.isEmpty())
    }

    @Test
    fun `stopping also deletes what was cut off on its way`() {
        isAnswerLost = true
        assertEquals(Problem.Offline, days.share(DaySharing(), "d"))
        isAnswerLost = false
        assertEquals(1, files.size)
        assertNull(days.stop())
        assertTrue(files.isEmpty(), "${files.keys}")
        isNameLost = true
        assertEquals(Problem.Offline, days.share(DaySharing(), "d"))
        isNameLost = false
        assertNull(days.stop())
        assertTrue(files.isEmpty(), "${files.keys}")
    }

    @Test
    fun `what is moved to a private area goes also from the older files`() {
        save(Area("health", "Salud"), Action("b", "Terapia", LocalDate(2026, 12, 1)))
        db.write { add(Record(Database.newId(), "b", RecordType.DONE, LocalDate(2026, 12, 16), 0)) }
        days.share(DaySharing(privateAreas = setOf("health")), "d")
        assertTrue("Terapia" in files.getValue("d/2026-12-16.json"))
        now += Duration.ofDays(10)
        days.update()
        save(db.snapshot.actions.getValue("b").copy(place = "health"))
        days.update()
        assertTrue(files.values.none { "Terapia" in it })
    }

    @Test
    fun `a quantity is a number too`() {
        save(db.snapshot.actions.getValue("a").copy(unit = "kg"))
        db.write { add(Record(Database.newId(), "a", RecordType.DONE, day, 0, day, quantity = 82.5)) }
        days.share(DaySharing(), "d")
        assertTrue(files.values.none { "82.5" in it || "kg" in it })
        days.share(DaySharing(withMeasures = true), "d")
        assertTrue("82.5" in files.values.last())
    }

    @Test
    fun `with the encrypted files at the top any other folder is good`() {
        account = account!!.copy(folder = "")
        assertNull(newDays().share(DaySharing(), "Urdimbre-días"))
        assertTrue(files.isNotEmpty())
    }

    @Test
    fun `never among the encrypted files nor out of the place`() {
        for (folder in listOf("", "/", "Datos/Urdimbre", "Datos/Urdimbre/x", "a/../b", "..")) {
            assertNotNull(days.share(DaySharing(), folder), folder)
        }
        assertTrue(files.isEmpty())
        assertNull(days.share(DaySharing(), "Datos"))
    }

    @Test
    fun `another account has not accepted it`() {
        days.share(DaySharing(), "d")
        account = account!!.copy(user = "eva")
        writes = 0
        done(day)
        assertNull(days.update())
        assertEquals(0, writes)
        assertNull(days.sharing)
    }
}
