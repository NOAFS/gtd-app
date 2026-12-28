// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.DaySharing
import gtd.core.DaysChoice
import gtd.core.Entity
import gtd.core.Period
import gtd.core.Measure
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Routine
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.AgeCrypto
import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
            files["$root/$path"] = bytes.toString(Charsets.ISO_8859_1).takeIf { path.endsWith(".age") } ?: bytes.decodeToString()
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
    private fun SharedDays.share(sharing: DaySharing, folder: String, days: Int = SharedDays.DAYS, publicHalf: String? = null) =
        share(DaysChoice(sharing, folder, days, publicHalf != null), publicHalf?.let { DaysKey(it) })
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
        assertEquals("Urdimbre-días", days.choice?.folder)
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
    fun `there are as many days as the person says`() {
        days.share(DaySharing(), "d", 30, null)
        assertEquals("d/2026-11-24" to 30, names().first() to files.size)
        assertNull(days.share(DaySharing(), "d", 3, null))
        assertEquals((21..23).map { "d/2026-12-$it" }, names())
        now += Duration.ofDays(1)
        newDays().update()
        assertEquals((22..24).map { "d/2026-12-$it" }, names())
        assertEquals(3, days.choice?.days)
    }

    private val crypto = AgeCrypto()
    private fun opened(name: String, key: String) =
        java.io.ByteArrayOutputStream().also {
            kage.Age.decryptStream(
                listOf(kage.crypto.mlkem.MlKem768X25519Identity.decode(key)), files.getValue(name).toByteArray(Charsets.ISO_8859_1).inputStream(), it,
            )
        }.toByteArray().decodeToString()

    @Test
    fun `encrypted they open only with their key and nothing readable is left`() {
        days.share(DaySharing(), "d", 10, null)
        files["d/mine.json"] = "x"
        val key = crypto.newKey()
        assertNull(days.share(DaySharing(), "d", 10, crypto.publicHalf(key)))
        assertEquals((14..23).map { "d/2026-12-$it.json.age" } + "d/mine.json", files.keys.toList())
        assertTrue(files.values.none { "Leer" in it })
        assertTrue("Leer" in opened("d/2026-12-23.json.age", key))
        writes = 0
        newDays().update()
        assertEquals(0, writes)

        val other = crypto.newKey()
        assertNull(days.share(DaySharing(), "d", 8, crypto.publicHalf(other)))
        assertEquals(9, files.size)
        assertTrue("Leer" in opened("d/2026-12-16.json.age", other))
        assertTrue(runCatching { opened("d/2026-12-16.json.age", key) }.isFailure)

        assertNull(days.share(DaySharing(), "d", 8, null))
        assertEquals((16..23).map { "d/2026-12-$it" } + "d/mine", names())
        assertNull(days.stop())
        assertEquals(setOf("d/mine.json"), files.keys.toSet())
    }

    @Test
    fun `with a password the key is beside the files and goes with them`() {
        fun keyWith(password: String): Pair<String, DaysKey> = crypto.newKey().let { it to DaysKey(crypto.publicHalf(it), crypto.lockKey(it, password)) }
        fun keyIn(folder: String, password: String) = crypto.unlockKey(files.getValue("$folder/key.age").toByteArray(Charsets.ISO_8859_1), password)

        // As someone of version 0.3.24, who keeps the key itself.
        val old = crypto.newKey()
        assertNull(days.share(DaySharing(), "d", 8, crypto.publicHalf(old)))
        assertFalse(days.hasPassword)
        assertNull(days.share(DaysChoice(DaySharing(withNotes = true), "d")))
        assertTrue("Leer" in opened("d/2026-12-23.json.age", old))

        val (first, locked) = keyWith("una")
        assertNull(days.share(DaysChoice(folder = "d"), locked))
        assertTrue(days.hasPassword)
        assertEquals(9, files.size)
        assertEquals(first, keyIn("d", "una"))
        assertTrue("Leer" in opened("d/2026-12-23.json.age", first))

        assertNull(days.share(DaysChoice(folder = "e/f")))
        assertEquals(9 to first, files.keys.count { it.startsWith("e/f/") } to keyIn("e/f", "una"))
        assertEquals(9, files.size)

        val (second, other) = keyWith("otra")
        failAfter = 0
        assertEquals(Problem.Offline, days.share(DaysChoice(folder = "e/f"), other))
        failAfter = Int.MAX_VALUE
        assertNull(newDays().update())
        assertEquals(9 to second, files.size to keyIn("e/f", "otra"))
        assertTrue("Leer" in opened("e/f/2026-12-16.json.age", second))

        assertNull(days.share(DaysChoice(folder = "e/f", isEncrypted = false)))
        assertEquals(8, files.keys.count { it.endsWith(".json") })
        assertEquals(8, files.size)
    }

    @Test
    fun `what was chosen is remembered after turning it off`() {
        assertNull(days.choice)
        val choice = DaysChoice(DaySharing(setOf("x"), withMeasures = true, withNotes = true), "d/e", 12, isEncrypted = false)
        days.share(choice)
        assertNull(days.stop())
        assertEquals(false to choice, newDays().let { it.isOn to it.choice })
    }

    @Test
    fun `a new key holds without a connection and the readable files go when there is one`() {
        days.share(DaySharing(), "d")
        val half = crypto.publicHalf(crypto.newKey())
        failAfter = 3
        assertEquals(Problem.Offline, days.share(DaySharing(), "d", 8, half))
        assertTrue(days.choice!!.isEncrypted)
        failAfter = Int.MAX_VALUE
        assertNull(newDays().update())
        assertEquals((16..23).map { "d/2026-12-$it.json.age" }, files.keys.toList())
        failAfter = 0
        assertEquals(Problem.Offline, days.share(DaySharing(), "d", 8, null))
        failAfter = Int.MAX_VALUE
        assertNull(days.stop())
        assertTrue(files.isEmpty(), "${files.keys}")
    }

    @Test
    fun `what stops being shared does not stay in older files`() {
        done(LocalDate(2026, 12, 16), "secreto")
        days.share(DaySharing(withNotes = true), "d", 11, null)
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
        assertFalse(days.isOn)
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
        assertTrue(days.isOn)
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
        days.share(DaySharing(privateAreas = setOf("health")), "d", 20, null)
        assertTrue("Terapia" in files.getValue("d/2026-12-16.json"))
        now += Duration.ofDays(10)
        days.update()
        save(db.snapshot.actions.getValue("b").copy(place = "health"))
        days.update()
        assertTrue(files.values.none { "Terapia" in it })
    }

    @Test
    fun `numbers go out only if asked, with their unit`() {
        save(db.snapshot.actions.getValue("a").copy(measures = mapOf("w" to Measure("Peso", isNumber = true, unit = "kg"))))
        db.write { add(Record(Database.newId(), "a", RecordType.DONE, day, 0, day, measures = mapOf("w" to 82.5))) }
        days.share(DaySharing(), "d")
        assertTrue(files.values.none { "82.5" in it || "kg" in it })
        days.share(DaySharing(withMeasures = true), "d")
        assertTrue("82.5" in files.values.last() && "\"kg\"" in files.values.last() && "\"from\": 1" !in files.values.last())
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
        assertFalse(days.isOn)
    }
}
