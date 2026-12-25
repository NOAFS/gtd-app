// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Entity
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Project
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Routine
import gtd.core.Status
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** A list in memory that behaves as the one of a server. */
internal class MemoryList : TaskList {
    val files = sortedMapOf<String, Pair<Int, String>>()
    var exists = false
    var version = 0
    var writes = 0
    /** How many calls work before the network fails. */
    var failAfter = Int.MAX_VALUE

    private fun call() {
        if (failAfter-- <= 0) throw SyncException(Problem.Offline)
    }

    override fun tag(): String? { call(); return if (exists) "$version" else null }
    override fun create(title: String) { call(); exists = true; version++ }
    override fun all(): List<TaskList.File> { call(); return files.map { (name, file) -> TaskList.File(name, "\"${file.first}\"", file.second) } }

    override fun put(name: String, text: String, etag: String?): Boolean {
        call()
        if (files[name]?.let { "\"${it.first}\"" } != etag) return false
        files[name] = ++version to text
        writes++
        return true
    }

    override fun delete(name: String, etag: String): Boolean {
        call()
        if (files[name]?.let { "\"${it.first}\"" } != etag) return name !in files
        files -= name
        version++
        return true
    }

    override fun deleteAll() { call(); files.clear(); exists = false }

    // What the person does in Nextcloud

    fun tasks() = files.values.map { ICalendar.read(it.second, ZoneId.of("UTC"))!! }
    fun edit(name: String, change: (VTodo) -> VTodo) {
        val (file, old) = files.entries.map { it.key to ICalendar.read(it.value.second, ZoneId.of("UTC"))!! }.single { it.second.name == name }
        files[file] = ++version to ICalendar.write(change(old), Instant.now())
    }
    fun add(task: VTodo, at: Instant = Instant.now().minusSeconds(1000)) {
        files["${task.uid}.ics"] = ++version to ICalendar.write(task, at)
    }
}

class SharedTasksTest {
    private val day = LocalDate(2026, 12, 23)
    private val list = MemoryList()
    private val db = Database(BundledSQLiteDriver(), ":memory:") { Instant.parse("2026-12-23T12:00:00Z").toEpochMilli() }
    private var account: Account? = Account("https://x/remote.php/dav/files/ana/", "ana", "p", "GTD")
    private val shared = newShared()

    private fun newShared() = SharedTasks(db, { account }, { ZoneId.of("UTC") }) { list }

    private fun save(vararg entities: Entity) = db.write { entities.forEach(::put) }
    private fun action(id: String, name: String = id) = Action(id, name, day)
    private fun done(id: String) = db.write { add(Record(Database.newId(), id, RecordType.DONE, day, 0)) }
    private fun isOpen(id: String) = db.snapshot.records.of(id).none { it.type == RecordType.DONE }
    private fun names() = list.tasks().map { it.name }.sorted()

    @Test
    fun `a task with an impossible date does not stop the others`() {
        save(action("a"))
        assertNull(shared.share(Sharing(), "Urdimbre"))
        for ((n, date) in listOf("+9999999991231T235959Z", "-9999999990101T000000Z", "+9999999991231T235959", "99999999").withIndex()) {
            val dates = listOf("DUE", "COMPLETED", "LAST-MODIFIED").joinToString("\r\n") { "$it:$date" }
            list.files["$n.ics"] = ++list.version to
                "BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:$n\r\nSUMMARY:odd $n\r\nSTATUS:NEEDS-ACTION\r\n$dates\r\nEND:VTODO\r\nEND:VCALENDAR"
        }
        save(action("b"))
        for (zone in listOf("Europe/Madrid", "America/Los_Angeles")) {
            assertNull(SharedTasks(db, { account }, { ZoneId.of(zone) }) { list }.update(), zone)
        }
        assertEquals(listOf("a", "b"), names())
        assertEquals(4, db.snapshot.captures.size)
    }

    @Test
    fun `it does nothing until it is turned on`() {
        save(action("a"))
        assertNull(shared.update())
        assertFalse(list.exists)
    }

    @Test
    fun `only simple tasks that can be done now are shown, and without notes`() {
        save(
            Area("private", "Salud"), Area("home", "Casa"), Project("p", "Obra", day, place = "private"),
            action("plain").copy(note = "un secreto", place = "home", importance = Importance.ESSENTIAL, due = LocalDate(2026, 12, 30)),
            action("in private").copy(place = "p"),
            action("routine").copy(routine = mapOf(day to Routine(Cadence.Every(1, Period.DAY, day)))),
            action("paused").copy(status = mapOf(day to Status.PAUSED)),
            action("waiting").copy(status = mapOf(day to Status.WAITING)),
            action("later").copy(visibleFrom = LocalDate(2027, 1, 1)),
            action("already done"),
        )
        done("already done")
        assertNull(shared.share(Sharing(setOf("private")), "GTD"))
        assertEquals(listOf("plain"), names())
        assertFalse("secreto" in list.files.values.single().second)
        assertEquals(1, list.tasks().single().priority)

        shared.share(Sharing(setOf("private"), withNotes = true), "GTD")
        assertEquals("un secreto", list.tasks().single().note)
        shared.share(Sharing(), "GTD")
        assertEquals(listOf("in private", "plain"), names())
    }

    @Test
    fun `deleting a private area does not share what was in it`() {
        save(Area("health", "Salud"), Area("mind", "Mente", parent = "health"), Project("clinic", "Clínica", day, place = "mind"))
        save(action("a").copy(place = "clinic"), action("b").copy(place = "health"), action("c"))
        shared.share(Sharing(privateAreas = setOf("health")), "GTD")
        assertEquals(listOf("c"), names())
        db.write { delete(db.snapshot.areas.getValue("health")) }
        assertNull(shared.update())
        assertEquals(listOf("c"), names())
        // Putting it somewhere else is deciding again.
        save(Area("home", "Casa"), db.snapshot.actions.getValue("b").copy(place = "home"))
        assertNull(shared.update())
        assertEquals(listOf("b", "c"), names())
    }

    @Test
    fun `deleting something inside a private area does not share what was in it`() {
        save(Area("health", "Salud"), Area("mind", "Mente", parent = "health"), Area("deep", "Terapia", parent = "mind"))
        save(action("a").copy(place = "deep"), action("b"))
        shared.share(Sharing(privateAreas = setOf("health")), "GTD")
        for (area in listOf("deep", "mind", "health")) {
            db.write { delete(db.snapshot.areas.getValue(area)) }
            assertNull(shared.update())
            assertEquals(listOf("b"), names(), area)
        }
    }

    @Test
    fun `a text cannot become another field, nor another task`() {
        val evil = "x\r\nSTATUS:COMPLETED\nEND:VTODO\rBEGIN:VTODO\u0000\u2028UID:y\\"
        save(action("a", evil).copy(note = evil, place = "p"), Project("p", "a,b;c\nRRULE:FREQ=DAILY", day))
        shared.share(Sharing(withNotes = true), "GTD")
        val text = list.files.values.single().second
        val lines = text.replace("\r\n ", "").split("\r\n")
        assertEquals(1, lines.count { it == "BEGIN:VTODO" })
        assertTrue(lines.none { it.startsWith("RRULE") || it == "STATUS:COMPLETED" || '\n' in it || '\r' in it })
        assertFalse(list.tasks().single().isDone)
        assertNull(shared.update())
        assertTrue(isOpen("a"))
    }

    @Test
    fun `it says nothing twice`() {
        save(action("a"), action("b"))
        shared.share(Sharing(), "GTD")
        assertEquals(2, list.writes)
        repeat(3) { assertNull(newShared().update()) }
        assertEquals(2, list.writes)
        val calls = 5
        list.failAfter = calls
        shared.update()
        assertEquals(calls - 1, list.failAfter, "With nothing new, one question is enough")
    }

    @Test
    fun `ticking works in both directions, and can be taken back`() {
        save(action("a"), action("b"))
        shared.share(Sharing(), "GTD")
        list.edit("a") { it.copy(isDone = true, completed = Instant.parse("2026-12-23T09:00:00Z")) }
        shared.update()
        assertFalse(isOpen("a"))
        assertTrue(list.tasks().single { it.name == "a" }.isDone, "It stays there, ticked")
        list.edit("a") { it.copy(isDone = false, completed = null) }
        shared.update()
        assertTrue(isOpen("a"))

        done("b")
        shared.update()
        assertTrue(list.tasks().single { it.name == "b" }.isDone)
        assertEquals(1, db.snapshot.records.of("b").size)
    }

    @Test
    fun `the app rules over everything else`() {
        save(action("a"), action("b"), action("c"))
        shared.share(Sharing(), "GTD")
        list.edit("a") { it.copy(name = "cambiada") }
        list.files.remove("b.ics")
        list.version++
        save(action("c", "c nueva"))
        shared.update()
        assertEquals(listOf("a", "b", "c nueva"), names())
        db.write { delete(before.actions.getValue("a")) }
        shared.update()
        assertEquals(listOf("b", "c nueva"), names())
    }

    @Test
    fun `what is added there goes to the inbox once`() {
        shared.share(Sharing(), "GTD")
        list.add(VTodo("1", "Pan", "integral", java.time.LocalDate.of(2027, 1, 3)))
        list.add(VTodo("2", "Ya hecha", isDone = true))
        list.add(VTodo("3", "Se está escribiendo"), Instant.now())
        repeat(2) { shared.update() }
        assertEquals(listOf("Pan\n2027-01-03\nintegral"), db.snapshot.captures.values.map { it.text })
        assertEquals(listOf("Se está escribiendo", "Ya hecha"), names())
        db.write { delete(before.captures.values.single()) }
        shared.update()
        assertTrue(db.snapshot.captures.isEmpty())
    }

    @Test
    fun `turning it off removes the list and leaves the phone as it was`() {
        save(action("a"))
        shared.share(Sharing(), "GTD")
        list.failAfter = 0
        assertEquals(Problem.Offline, shared.stop())
        assertEquals(Sharing(), shared.sharing, "Until it is gone from the server, it is on")
        list.failAfter = Int.MAX_VALUE
        assertNull(shared.stop())
        assertNull(shared.sharing)
        assertFalse(list.exists)
        assertTrue(isOpen("a"))
    }

    @Test
    fun `accepting it for a server is not accepting it for another`() {
        save(action("a"))
        shared.share(Sharing(), "GTD")
        val first = account!!
        account = null
        assertNull(shared.update())
        account = first.copy(password = "otra")
        assertNull(shared.update())
        assertEquals(Sharing(), shared.sharing)
        val calls = list.writes
        account = first.copy(url = "https://y/remote.php/dav/files/ana/")
        save(action("b"))
        assertNull(shared.update())
        assertNull(shared.sharing)
        assertEquals(calls, list.writes)
    }

    @Test
    fun `losing the list or the phone changes nothing in the app`() {
        save(action("a"), action("b"))
        shared.share(Sharing(), "GTD")
        list.deleteAll()
        assertNull(shared.update())
        assertFalse(list.exists, "Who deletes the list there does not want it back")
        assertNull(shared.sharing)
        assertTrue(isOpen("a"))
        shared.share(Sharing(), "GTD")
        assertEquals(listOf("a", "b"), names())
        // As after installing again: the phone remembers nothing of what it had written.
        db.setLocal("nextcloudTasks", null)
        done("a")
        shared.share(Sharing(), "GTD")
        assertEquals(listOf("b"), names())
        assertTrue(isOpen("b"))
    }

    @Test
    fun `with cuts at any point, everything ends up the same and nothing is lost`() {
        for (seed in 1..150) {
            val random = Random(seed)
            val list = MemoryList()
            val db = Database(BundledSQLiteDriver(), ":memory:") { Instant.parse("2026-12-23T12:00:00Z").toEpochMilli() }
            val shared = SharedTasks(db, { Account("https://x/remote.php/dav/files/ana/", "ana", "p", "GTD") }, { ZoneId.of("UTC") }) { list }
            fun isDone(id: String) = db.snapshot.records.of(id).isNotEmpty()
            shared.share(Sharing(), "GTD")
            val added = HashSet<String>()
            val ticked = HashSet<String>()
            repeat(25) { step ->
                when (random.nextInt(4)) {
                    0 -> db.write { put(action("t$step")) }
                    1 -> list.add(VTodo("n$step", "nueva $step")).also { added += "nueva $step" }
                    2 -> list.tasks().filter { it.uid.endsWith("@urdimbre") && !it.isDone }.randomOrNull(random)?.let { task ->
                        list.edit(task.name) { it.copy(isDone = true, completed = Instant.parse("2026-12-23T09:00:00Z")) }
                        ticked += task.name
                    }
                    3 -> db.snapshot.actions.keys.filterNot(::isDone).randomOrNull(random)?.let { id ->
                        db.write { add(Record(Database.newId(), id, RecordType.DONE, day, 0)) }
                    }
                }
                list.failAfter = if (random.nextBoolean()) random.nextInt(8) else Int.MAX_VALUE
                shared.update()
                list.failAfter = Int.MAX_VALUE
            }
            repeat(3) { assertNull(shared.update(), "seed $seed") }
            assertEquals(added, db.snapshot.captures.values.mapTo(HashSet()) { it.text }, "seed $seed")
            assertEquals(added.size, db.snapshot.captures.size, "seed $seed")
            assertEquals(emptyList(), ticked.filterNot(::isDone), "seed $seed")
            for (task in list.tasks()) assertEquals(isDone(task.name), task.isDone, "seed $seed ${task.name}")
            for (action in db.snapshot.actions.keys.filterNot(::isDone)) assertTrue(list.tasks().any { it.name == action }, "seed $seed")
            db.close()
        }
    }
}
