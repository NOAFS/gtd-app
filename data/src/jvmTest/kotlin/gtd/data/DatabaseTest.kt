// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import kotlinx.serialization.json.JsonElement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Entity
import gtd.core.Outcome
import gtd.core.Horizon
import gtd.core.Period
import gtd.core.Plan
import gtd.core.Project
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Routine
import gtd.core.Status
import gtd.core.Step
import gtd.core.log.Body
import gtd.core.log.Change
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTime

private val DAY = LocalDate(2026, 3, 2)

/** Everything a person could notice, to compare two phones. */
private fun Snapshot.contents() =
    Kinds.all.associate { it.name to all(it).toSortedMap().toMap() } to records.all.sortedBy { it.id }.toList()

/** Sends to [other] some or all of what it lacks, as synchronisation does. */
private fun Database.sendTo(other: Database, most: Int = Int.MAX_VALUE) {
    for (device in heads().keys) other.receive(changes(device, other.heads()[device] ?: 0, most))
}

class DatabaseTest {
    private val folder: File = Files.createTempDirectory("gtd").toFile()
    private val open = ArrayList<Database>()
    private var now = 1_000_000L

    private fun phone(name: String, clock: () -> Long = { now++ }) =
        Database(BundledSQLiteDriver(), File(folder, name).path, clock).also { open += it }

    private fun meet(a: Database, b: Database) {
        a.sendTo(b)
        b.sendTo(a)
        assertEquals(a.snapshot.contents(), b.snapshot.contents())
    }

    private fun Database.action(id: String = "x") = snapshot.actions.getValue(id)

    @AfterTest fun clean() {
        open.forEach { runCatching { it.close() } }
        folder.deleteRecursively()
    }

    /** What is read in a shorter way must give the same, and what is not as the app writes it must not pass. */
    @Test fun changesAreReadTheSameHoweverTheyAreWritten() {
        phone("a").close()
        fun insert(device: String, seq: Int, body: String) = BundledSQLiteDriver().open(File(folder, "a").path).use { db ->
            db.prepare("INSERT INTO change (device, seq, time, kind, entity, body) VALUES (?, ?, 5, '', '', ?)").use {
                it.bindText(1, device)
                it.bindLong(2, seq.toLong())
                it.bindText(3, body)
                it.step()
            }
        }
        insert("one", 1, """{"type":"set","kind":"action","id":"x","field":"name","value":"}\"{"}""")
        insert("one", 2, """{"kind":"action","type":"set","id":"x","field":"created","value":"2026-03-02"}""")
        insert("two", 1, """{"type":"record","record":{"id":"r","actionId":"x","type":"DONE","day":"2026-03-02","sequence":1}}""")
        insert("two", 2, """{"record":{"id":"s","actionId":"x","type":"DONE","day":"2026-03-03","sequence":2},"type":"record"}""")
        val a = phone("a")
        assertEquals("}\"{" to DAY, a.action().run { name to created })
        assertEquals(listOf("r", "s"), a.snapshot.records.of("x").map { it.id })
        assertEquals(mapOf("one" to 2L, "two" to 2L), a.heads())
        a.close()
        insert("two", 3, """{"type":"record","record":{"id":"t","actionId":"x","type":"DONE","day":"2026-03-03","sequence":2},"new":1}""")
        assertFailsWith<IllegalArgumentException> { phone("a") }
    }

    @Test fun everythingIsThereAfterReopening() {
        val a = phone("a")
        val action = Action(
            "x", "Name", DAY, note = "Note", place = "p", tags = mapOf("t" to true), steps = mapOf("s" to Step("Step")),
            routine = mapOf(DAY to Routine(Cadence.Every(2, Period.WEEK, DAY), Period.WEEK)),
            status = mapOf(DAY to Status.PAUSED), minutes = 5,
        )
        a.write {
            put(action)
            put(Project("p", "Project", DAY))
            add(Record("r", "x", RecordType.DONE, DAY, 0))
        }
        a.setLocal("draft", "text")
        a.close()
        val again = phone("a")
        assertEquals(action, again.action())
        assertEquals(1, again.snapshot.records.of("x").size)
        assertEquals("text", again.local("draft"))
        assertEquals(a.device, again.device)
        assertEquals(a.snapshot.contents(), again.snapshot.contents())
    }

    @Test fun onlyWhatChangesIsWritten() {
        val a = phone("a")
        a.write { put(Action("x", "Name", DAY)) }
        val before = a.heads().getValue(a.device)
        a.write { put(a.action().copy(minutes = 5)) }
        assertEquals(before + 1, a.heads().getValue(a.device))
        a.write { put(a.action()) }
        assertEquals(before + 1, a.heads().getValue(a.device))
    }

    @Test fun aFailedWriteChangesNothing() {
        val a = phone("a")
        a.write { put(Action("x", "Name", DAY)) }
        val heads = a.heads()
        assertFailsWith<IllegalStateException> {
            a.write {
                put(a.action().copy(name = "Other"))
                error("stop")
            }
        }
        assertEquals("Name", a.action().name)
        assertEquals(heads, a.heads())
    }

    @Test fun differentFieldsJoinAndTheSameOneTakesTheLast() {
        val (a, b) = phone("a") to phone("b")
        a.write { put(Action("x", "Name", DAY)) }
        meet(a, b)
        a.write { put(a.action().copy(name = "From a", minutes = 10, tags = mapOf("1" to true))) }
        b.write { put(b.action().copy(name = "From b", due = DAY, tags = mapOf("2" to true))) }
        meet(a, b)
        assertEquals("From b", a.action().name)
        assertEquals(10, a.action().minutes)
        assertEquals(DAY, a.action().due)
        assertEquals(setOf("1", "2"), a.action().tags.keys)
    }

    @Test fun twoNotesKeepBothTextsUntilSomeoneTidiesThem() {
        val (a, b) = phone("a") to phone("b")
        a.write { put(Action("x", "Name", DAY, note = "Start")) }
        meet(a, b)
        a.write { put(a.action().copy(note = "From a")) }
        b.write { put(b.action().copy(note = "From b")) }
        meet(a, b)
        assertEquals("From a\n\nFrom b", a.action().note)
        b.write { put(b.action().copy(note = "Tidy")) }
        meet(a, b)
        assertEquals("Tidy", a.action().note)
    }

    @Test fun editingBeatsDeleting() {
        val (a, b) = phone("a") to phone("b")
        a.write { put(Action("x", "Name", DAY)); put(Action("y", "Other", DAY)) }
        meet(a, b)
        b.write { put(b.action().copy(name = "Edited")) }
        a.write { delete(a.action()); delete(a.action("y")) }
        assertNull(a.snapshot.actions["x"])
        meet(a, b)
        assertEquals("Edited", a.action().name)
        assertNull(a.snapshot.actions["y"])
        val gone = Action("y", "Other", DAY)
        a.write { put(gone) }
        meet(a, b)
        assertEquals(gone, b.action("y"))
    }

    @Test fun whatLivedInADeletedAreaIsLoose() {
        val (a, b) = phone("a") to phone("b")
        a.write { put(Area("area", "Area")) }
        meet(a, b)
        b.write { put(Action("x", "Name", DAY, place = "area")) }
        a.write { delete(a.snapshot.areas.getValue("area")) }
        meet(a, b)
        assertNull(a.snapshot.place(a.action().place))
        assertEquals(listOf("x"), a.snapshot.agenda.next(DAY).map { it.id })
    }

    @Test fun outcomesOfTheSamePlanAddUp() {
        val (a, b) = phone("a") to phone("b")
        val id = Plan.idOf(Horizon.WEEK, DAY)
        a.write { put(Plan(id, mapOf("1" to Outcome("One")))) }
        b.write { put(Plan(id, mapOf("2" to Outcome("Two")))) }
        meet(a, b)
        assertEquals(setOf("1", "2"), a.snapshot.plans.getValue(id).outcomes.keys)
    }

    @Test fun aWrongClockDoesNotUndoSomethingNewer() {
        val fast = phone("a", clock = { 9_000_000_000 })
        val b = phone("b")
        fast.write { put(Action("x", "Fast", DAY)) }
        meet(fast, b)
        b.write { put(b.action().copy(name = "Later")) }
        meet(fast, b)
        assertEquals("Later", fast.action().name)
    }

    @Test fun gapsAreRefusedAndNothingIsStored() {
        val (a, b) = phone("a") to phone("b")
        a.write { put(Action("x", "Name", DAY, minutes = 5)) }
        val all = a.changes(a.device, 0, 100)
        assertFailsWith<IllegalArgumentException> { b.receive(all.drop(1)) }
        assertEquals(emptyMap(), b.heads())
        b.receive(all)
        b.receive(all)
        assertEquals(a.snapshot.contents(), b.snapshot.contents())
    }

    @Test fun aRestoredCopyBecomesANewDevice() {
        val a = phone("a")
        val b = phone("b")
        a.write { put(Action("x", "Name", DAY, note = "Start")) }
        a.copyTo(File(folder, "old").path)
        a.write { put(a.action().copy(name = "After the copy", note = "After")) }
        meet(a, b)
        val restored = phone("old")
        val keep = restored.heads().getValue(restored.device)
        restored.write { put(restored.action().copy(name = "Restored", note = "One")) }
        restored.write { put(restored.action().copy(note = "Two")) }
        restored.write { put(Action("y", "New", DAY)) }
        restored.write { delete(restored.action("y")) }
        val before = restored.snapshot.contents()
        restored.renewDevice(keep)
        assertNotEquals(a.device, restored.device)
        assertEquals(before, restored.snapshot.contents())
        meet(b, restored)
        assertEquals("After\n\nTwo", b.action().note)
        assertNull(b.snapshot.actions["y"])
        restored.close()
        assertEquals(b.snapshot.contents(), phone("old").snapshot.contents())
    }

    /** Three phones make thousands of random changes offline and meet now and then, in part. */
    @Test fun phonesAlwaysEndUpTheSame() {
        for (seed in 1..6) {
            val random = Random(seed)
            val phones = (1..3).map { n -> phone("$seed-$n", clock = { now++ + n * random.nextLong(5_000) }) }
            var ids = 0
            repeat(1500) {
                phones.random(random).randomChange(random) { "r${ids++}" }
                if (random.nextInt(12) == 0) {
                    val (from, to) = phones.shuffled(random)
                    from.sendTo(to, most = random.nextInt(1, 40))
                }
            }
            repeat(2) { for (from in phones) for (to in phones) if (from !== to) from.sendTo(to) }
            val expected = phones[0].snapshot.contents()
            assertTrue(expected.second.isNotEmpty())
            for (phone in phones) {
                assertEquals(expected, phone.snapshot.contents(), "seed $seed")
                phone.close()
            }
            for (n in 1..3) assertEquals(expected, phone("$seed-$n").snapshot.contents(), "seed $seed, reopened")
        }
    }

    private fun Database.randomChange(random: Random, newId: () -> String) {
        fun some(prefix: String) = prefix + random.nextInt(8)
        val day = DAY.plus(random.nextInt(20), DateTimeUnit.DAY)
        val now = snapshot
        val entity: Entity = when (random.nextInt(4)) {
            0 -> (now.areas[some("area")] ?: Area(some("area"), "Area")).copy(parent = some("area"))
            1 -> (now.projects[some("project")] ?: Project(some("project"), "Project", DAY)).let {
                it.copy(note = it.note + random.nextInt(9), status = it.status + (day to Status.entries.random(random)))
            }
            else -> (now.actions[some("action")] ?: Action(some("action"), "Action", DAY)).let {
                when (random.nextInt(5)) {
                    0 -> it.copy(name = "Name ${random.nextInt(99)}")
                    1 -> it.copy(note = "${it.note} ${random.nextInt(99)}")
                    2 -> it.copy(tags = if (random.nextBoolean()) it.tags + (some("t") to true) else it.tags - some("t"))
                    3 -> it.copy(minutes = random.nextInt(60).takeIf { m -> m > 5 }, place = some("project"))
                    else -> it.copy(routine = it.routine + (day to Routine(Cadence.Every(1 + random.nextInt(3), Period.DAY, DAY))))
                }
            }
        }
        write {
            when (random.nextInt(10)) {
                0 -> delete(entity)
                in 1..5 -> {
                    val marks = now.records.of(entity.id)
                    val undo = random.nextInt(4) == 0 && marks.isNotEmpty()
                    val type = if (undo) RecordType.UNDONE else RecordType.entries.filter { it != RecordType.UNDONE }.random(random)
                    add(Record(newId(), entity.id, type, day, 0, cancels = if (undo) setOf(marks.random(random).id) else emptySet()))
                }
                else -> put(entity)
            }
        }
    }

    @Test fun undoingLeavesWhatTheOtherPhoneChanged() {
        val a = phone("a")
        val b = phone("b")
        val old = Action("x", "Read", DAY)
        a.write { put(old) }
        meet(a, b)
        val new = old.copy(name = "Read more")
        a.write { put(new) }
        b.write { put(b.snapshot.actions.getValue("x").copy(minutes = 20)) }
        meet(a, b)
        a.write { put(old, from = new) }
        assertEquals(old.copy(minutes = 20), a.snapshot.actions["x"])
    }

    @Test fun whatANewerVersionAddsIsKeptAndDoesNotHideTheRest() {
        val a = phone("a")
        a.write { put(Action("x", "Read", DAY)) }
        fun fromNewer(seq: Long, field: String, value: String) =
            Change("newer", seq, 5_000_000 + seq, Body.Set("action", "x", field, JsonPrimitive(value)))
        a.receive(listOf(fromNewer(1, "importance", "HUGE"), fromNewer(2, "colour", "red")))
        assertEquals(Action("x", "Read", DAY), a.snapshot.actions["x"])
        a.write { put(a.snapshot.actions.getValue("x").copy(minutes = 5)) }
        assertEquals(listOf("minutes"), a.changes(a.device, 0, 100).drop(2).map { (it.body as Body.Set).field })
    }

    @Test fun listenersEndUpWithTheLatest() {
        val a = phone("a", clock = { 1 })
        var last = 0
        a.listen { last = it.actions.size }
        val threads = List(4) { t -> kotlin.concurrent.thread { repeat(50) { n -> a.write { put(Action("$t-$n", "x", DAY)) } } } }
        threads.forEach { it.join() }
        assertEquals(200, last)
    }

    @Test fun tenYearsOfUse() {
        val a = phone("a")
        a.write { repeat(1500) { put(Action("a$it", "Action number $it", DAY, minutes = 10, place = "p")) } }
        repeat(150) { block ->
            a.write { repeat(1000) { add(Record("${block}-$it", "a${it % 60}", RecordType.DONE, DAY.plus(block * 24 + it / 40, DateTimeUnit.DAY), 0, DAY)) } }
        }
        a.close()
        lateinit var again: Database
        val opening = measureTime { again = phone("a") }
        val touch = measureTime { repeat(50) { again.write { add(Record("new$it", "a$it", RecordType.DONE, DAY, 0)) } } } / 50
        val today = measureTime { again.snapshot.agenda.today(LocalDate(2036, 1, 1)) }
        val erasing = measureTime {
            again.write { repeat(60) { delete(again.action("a$it")) } }
            now += 86_400_000L
            again.eraseOld(0)
        }
        println("SPEED erase $erasing, open $opening, touch $touch, today $today, file ${File(folder, "a").length() / 1024} KB")
    }

    @Test fun whatANewerVersionAddsDoesNotHideTheRest() {
        val phone = phone("old")
        phone.write { put(Action("a", "Call", DAY, minutes = 5)) }
        fun fromNewer(seq: Long, field: String, value: JsonElement) = Change("newer", seq, now++, Body.Set("action", "a", field, value))
        phone.receive(
            listOf(
                fromNewer(1, "status/$DAY", JsonPrimitive("DELEGATED")), fromNewer(2, "variants", JsonPrimitive("by mood")),
                fromNewer(3, "minutes", JsonPrimitive(10)),
            ),
        )
        assertEquals(Action("a", "Call", DAY, minutes = 10), phone.snapshot.actions["a"])
        // Changing something else here does not erase what was not understood.
        phone.write { put(phone.snapshot.actions.getValue("a").copy(name = "Call back")) }
        assertEquals(listOf("name"), phone.changes(phone.device, 0, 99).takeLast(1).map { (it.body as Body.Set).field })
    }
}
