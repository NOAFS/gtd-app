// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Capture
import gtd.core.Kept
import gtd.core.Record
import gtd.core.RecordType
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Looks for the texts in the files themselves: that they are not seen in the app says nothing. */
class ErasingTest {
    private val root = createTempDirectory().toFile()
    private val day = LocalDate(2026, 3, 11)
    private var time = 1_800_000_000_000
    private val phones = ArrayList<Phone>()

    private inner class Phone(val name: String) {
        val folder = File(root, name)
        val copies = Copies(BundledSQLiteDriver(), folder) { time++ }
        var db = copies.open("installation-$name").db
        var today = day

        init { phones += this }

        fun pass(days: Int) {
            time += days * 86_400_000L
            today = today.plus(days, DateTimeUnit.DAY)
            copies.tidy(db, today)
        }

        fun has(text: String) = folder.walk().filter { it.isFile }.filter { text in it.readBytes().toString(Charsets.ISO_8859_1) }.map { it.name }.toList()

        fun reopen() {
            db.close()
            db = copies.open("installation-$name").db
        }

        fun action(id: String) = db.snapshot.actions[id]
    }

    private fun Phone.sendTo(other: Phone) {
        for ((device, seq) in db.heads()) {
            if (device != other.db.device) other.db.receive(db.changes(device, other.db.heads()[device] ?: 0, seq.toInt()))
        }
    }

    private fun meet(a: Phone, b: Phone) = repeat(2) {
        a.sendTo(b)
        b.sendTo(a)
    }

    private fun assertGone(phone: Phone, vararg texts: String) = texts.forEach { assertEquals(emptyList(), phone.has(it), it) }

    @AfterTest fun clean() {
        phones.forEach { it.db.close() }
        root.deleteRecursively()
    }

    private fun Phone.sample() {
        db.write {
            put(Area("area", "SecretArea"))
            put(Action("gone", "SecretName", day, place = "area", note = "SecretNote"))
            put(Action("stays", "OldTitle", day))
            put(Capture("capture", "SecretCapture", day))
            add(Record("r1", "gone", RecordType.DONE, day, 0, note = "SecretMark", quantity = 7.0))
            add(Record("r2", "stays", RecordType.DONE, day, 0, note = "UndoneMark"))
            add(Record("r3", "stays", RecordType.DONE, day, 0, note = "GoodMark"))
        }
        db.write {
            put(db.snapshot.actions.getValue("stays").copy(name = "NewTitle"))
            add(Record("r4", "stays", RecordType.UNDONE, day, 0, cancels = setOf("r2")))
        }
        copies.makeDaily(db, today)
    }

    private fun Phone.throwAway() = db.write {
        delete(Area("area", ""))
        delete(Action("gone", "", day))
        delete(Capture("capture", "", day))
        put(Kept("gone", "SecretName", once = true))
    }

    private val secrets = arrayOf("SecretArea", "SecretName", "SecretNote", "SecretCapture", "SecretMark")

    @Test fun afterThirtyDaysNothingIsLeftNorInTheCopies() {
        val a = Phone("a")
        a.sample()
        a.throwAway()
        a.pass(29)
        for (text in secrets) assertTrue(a.has(text).size >= 2, "$text has to be in the database and in a copy: ${a.has(text)}")
        assertEquals(3, a.db.deletedInLastDays(DAYS_IN_TRASH).size)
        a.pass(2)
        assertGone(a, *secrets, "OldTitle", "UndoneMark")
        for (text in listOf("NewTitle", "GoodMark")) assertTrue(a.has(text).size >= 2, text)
        a.reopen()
        assertEquals("NewTitle", a.action("stays")!!.name)
        assertEquals(setOf("r1", "r3"), a.db.snapshot.records.all.map { it.id }.toSet())
        // It stays done on its day, for the statistics.
        assertEquals(day, a.db.snapshot.records.of("gone").single().day)
        assertTrue(a.folder.resolve("copies").listFiles()!!.isNotEmpty())
        val before = a.db.erasures
        a.pass(1)
        assertEquals(before, a.db.erasures)
    }

    @Test fun oldTextsWaitForAWeekSoAsNotToUploadEverythingEachDay() {
        val a = Phone("a")
        a.db.write { put(Action("x", "Text0", day)) }
        for (i in 1..60) {
            a.db.write { put(a.action("x")!!.copy(name = "Text$i")) }
            a.pass(1)
        }
        assertTrue(a.db.erasures in 3..5, "${a.db.erasures}")
        // The weekly and the monthly copy are from days on which it still had to be there.
        assertEquals(emptyList(), a.has("Text5\"").filterNot { it.startsWith("week-") || it.startsWith("month-") })
        a.pass(60)
        assertGone(a, "Text5\"")
        assertEquals("Text60", a.action("x")!!.name)
    }

    @Test fun theButtonErasesAtOnceOnEveryDevice() {
        val a = Phone("a")
        val b = Phone("b")
        a.sample()
        meet(a, b)
        b.copies.makeDaily(b.db, day)
        a.throwAway()
        meet(a, b)
        a.db.write {
            for (one in a.db.deletedInLastDays(DAYS_IN_TRASH)) erase(one)
            put(a.db.snapshot.kept.getValue("gone").copy(name = ""))
        }
        assertGone(a, *secrets)
        meet(a, b)
        assertGone(b, *secrets)
        for (phone in listOf(a, b)) {
            phone.reopen()
            assertEquals(emptyList(), phone.db.deletedInLastDays(DAYS_IN_TRASH))
            assertEquals(setOf("stays"), phone.db.snapshot.actions.keys)
        }
        // Whoever comes later never gets to have it.
        val c = Phone("c")
        meet(b, c)
        assertGone(c, *secrets)
        assertEquals(a.db.snapshot.actions, c.db.snapshot.actions)
    }

    /** Whoever goes back to an older copy finds what there was that day. Synchronising brings the rest, and what was erased goes again. */
    @Test fun goingBackToAnOlderCopyLosesNothingAndBringsNothingOddBack() {
        val a = Phone("a")
        val b = Phone("b")
        a.db.write {
            put(Action("gone", "SecretName", day))
            put(Action("stays", "Name0", day))
        }
        a.copies.makeDaily(a.db, day)
        for (i in 1..12) {
            a.db.write { put(a.action("stays")!!.copy(name = "Name$i")) }
            a.pass(1)
        }
        meet(a, b)
        a.db.write { erase(a.action("gone")!!) }
        meet(a, b)
        assertGone(b, "SecretName")
        val weekly = a.has("SecretName").single()
        assertTrue(weekly.startsWith("week-"), weekly)

        a.db.close()
        for (file in a.folder.walk().filter { it.isFile && it.name != weekly }.toList()) file.writeText("This is not a database. ".repeat(500))
        a.db = a.copies.open("installation-a").db
        assertEquals("SecretName", a.action("gone")?.name)
        a.db.write { put(Action("later", "WrittenInTheOldOne", day)) }
        meet(a, b)
        for (phone in listOf(a, b)) {
            assertEquals(mapOf("stays" to "Name12", "later" to "WrittenInTheOldOne"), phone.db.snapshot.actions.mapValues { it.value.name })
        }
        assertGone(b, "SecretName")
    }

    @Test fun whatWasBeingChangedElsewhereStaysWhole() {
        for (isByHand in listOf(true, false)) {
            val a = Phone("a$isByHand")
            val b = Phone("b$isByHand")
            a.db.write { put(Action("x", "Name", day, note = "Note")) }
            meet(a, b)
            b.db.write { put(b.action("x")!!.copy(minutes = 5)) }
            a.db.write { delete(a.action("x")!!) }
            if (isByHand) a.db.write { erase(Action("x", "", day)) } else a.pass(40)
            assertGone(a, "\"Note\"")
            meet(a, b)
            for (phone in listOf(a, b)) {
                phone.reopen()
                assertEquals("Name" to "Note", phone.action("x")?.let { it.name to it.note })
                assertEquals(5, phone.action("x")!!.minutes)
            }
        }
    }

    @Test fun whatWasPrivateGoesOnBeingSo() {
        val a = Phone("a")
        a.db.write {
            put(Area("top", "Top"))
            put(Area("middle", "Middle", parent = "top"))
            put(Action("x", "Inside", day, place = "middle"))
        }
        a.db.write { delete(Area("middle", "")) }
        val above = a.db.snapshot.placesAbove("middle").map { it.id }
        a.db.write { erase(Area("middle", "")) }
        a.reopen()
        assertEquals(above, a.db.snapshot.placesAbove("middle").map { it.id })
        assertGone(a, "Middle")
    }

    @Test fun aBroughtBackThingIsNotErased() {
        val a = Phone("a")
        val action = Action("x", "Name", day)
        a.db.write { put(action) }
        a.db.write { delete(action) }
        a.pass(10)
        a.db.write { put(action) }
        a.pass(40)
        a.reopen()
        assertEquals(action, a.action("x"))
        a.db.write { delete(action) }
        a.pass(40)
        assertNull(a.action("x"))
        assertGone(a, "\"Name\"")
    }
}
