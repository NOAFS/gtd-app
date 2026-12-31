// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Capture
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopiesTest {
    private val folder = createTempDirectory().toFile()
    private var time = 1000L
    private val copies = Copies(BundledSQLiteDriver(), folder) { time++ }
    private val day = LocalDate(2026, 3, 11)

    @AfterTest fun clean() { folder.deleteRecursively() }

    private fun Database.note(id: String) = write { put(Capture(id, id, day)) }

    @Test fun aDamagedFileIsReplacedByTheLastCopy() {
        for (damage in listOf<(File) -> Unit>(
            { it.writeText("This is not a database. ".repeat(500)) },
            { file -> RandomAccessFile(file, "rw").use { f -> for (at in 4096L until f.length() step 512) { f.seek(at); f.write(ByteArray(300) { 0x5A }) } } },
        )) {
            folder.deleteRecursively()
            val before = copies.open("a").db.run {
                note("one")
                copies.makeDaily(this, day)
                note("two")
                close()
                device
            }
            damage(File(folder, "gtd.db"))
            val opened = copies.open("a")
            assertEquals(day, opened.recoveredFrom)
            assertEquals(setOf("one"), opened.db.snapshot.captures.keys)
            assertNotEquals(before, opened.db.device)
            assertTrue(folder.listFiles()!!.any { it.name.startsWith("damaged-") && it.list()!!.isNotEmpty() })
            opened.db.note("three")
            opened.db.close()
            copies.open("a").run {
                assertNull(recoveredFrom)
                assertEquals(setOf("one", "three"), db.snapshot.captures.keys)
                db.close()
            }
        }
    }

    @Test fun withoutCopiesItStartsEmpty() {
        folder.mkdirs()
        File(folder, "gtd.db").writeText("This is not a database. ".repeat(500))
        copies.open("a").run {
            assertTrue(recoveredFrom != null && db.snapshot.captures.isEmpty())
            db.close()
        }
    }

    @Test fun sevenCopiesAndOnlyWhenSomethingChanges() {
        val db = copies.open("a").db
        for (i in 0 until 10) {
            db.note("n$i")
            copies.makeDaily(db, day.plus(i, DateTimeUnit.DAY))
        }
        copies.makeDaily(db, day.plus(10, DateTimeUnit.DAY))
        assertEquals((3 until 10).map { "${day.plus(it, DateTimeUnit.DAY)}.db" }.toSet() + "week-$day.db", File(folder, "copies").list()!!.toSet())
        db.close()
    }

    @Test fun anOlderWeeklyAndMonthlyCopyAreKept() {
        val db = copies.open("a").db
        fun names() = File(folder, "copies").list()!!.toSet()
        fun age(prefix: String, today: LocalDate) = names().filter { it.startsWith(prefix) }.map { LocalDate.parse(it.removePrefix(prefix).removeSuffix(".db")).daysUntil(today) }
        for (i in 0 until 120) {
            val today = day.plus(i, DateTimeUnit.DAY)
            db.note("n$i")
            copies.tidy(db, today)
            if (i >= 7) assertTrue(age("week-", today).single() in 7..14, "$i: ${names()}")
            if (i >= 60) assertTrue(age("month-", today).single() in 14..60, "$i: ${names()}")
        }
        assertEquals(9, names().size)

        // Nothing changes any more, so nothing takes their place, and they stay.
        val kept = names()
        for (i in 120 until 500) copies.tidy(db, day.plus(i, DateTimeUnit.DAY))
        assertEquals(kept, names())

        // One left behind by a change that was cut short goes away.
        for (prefix in listOf("week-", "month-")) File(folder, "copies/${prefix}2020-01-01.db").writeText("old")
        copies.tidy(db, day.plus(500, DateTimeUnit.DAY))
        assertEquals(kept, names())
        db.close()
    }

    @Test fun ifTheDailyOnesAreDamagedTooTheWeeklyOneServes() {
        val db = copies.open("a").db
        for (i in 0 until 10) {
            db.note("n$i")
            copies.makeDaily(db, day.plus(i, DateTimeUnit.DAY))
        }
        db.close()
        for (file in listOf(File(folder, "gtd.db")) + File(folder, "copies").listFiles()!!.filter { it.name.startsWith("2026") }) file.writeText("This is not a database. ".repeat(500))
        copies.open("a").run {
            assertEquals(day, recoveredFrom)
            assertEquals(setOf("n0"), this.db.snapshot.captures.keys)
            this.db.close()
        }
    }

    @Test fun filesFromAnotherPhoneGetANewName() {
        val first = copies.open("a").db.run { note("one"); close(); device }
        copies.open("a").db.run { assertEquals(first, device); close() }
        copies.open("b").db.run {
            assertNotEquals(first, device)
            assertEquals(setOf("one"), snapshot.captures.keys)
            close()
        }
    }
}
