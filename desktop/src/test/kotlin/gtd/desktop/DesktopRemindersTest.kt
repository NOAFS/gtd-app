// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Measure
import gtd.core.Step
import gtd.data.Database
import gtd.ui.AppStore
import gtd.ui.CalendarName
import gtd.ui.Language
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toKotlinLocalDateTime

class DesktopRemindersTest {
    private class Written : Notices {
        val log = CopyOnWriteArrayList<String>()
        override val isPossible = true
        override fun show(id: String, title: String, text: String?, canBeDone: Boolean) { log += "$id: $title" + (text?.let { ", $it" } ?: "") + if (canBeDone) " [Hecho]" else "" }
        override fun hide(id: String) { log += "-$id" }
        override var onOpen: (String) -> Unit = {}
        override var onDone: (String) -> Unit = {}
        override fun close() { log += "closed" }
    }

    @Volatile private var time = LocalDateTime.of(2026, 3, 4, 8, 0)
    private val db = Database(BundledSQLiteDriver(), ":memory:", System::currentTimeMillis)
    private val store = AppStore(db) { time.toKotlinLocalDateTime() }
    private val notices = Written()
    private var whenBringing: () -> Unit = {}
    private val reminders = DesktopReminders(store, notices, { time }) { whenBringing() }

    init {
        Language.isOnComputer = true
        store.remindAndShowAppointmentsByDefault()
        db.listen { reminders.update() }
    }

    @AfterTest fun close() {
        Language.isOnComputer = false
        reminders.close()
        db.close()
    }

    /** The answer comes on another thread, and in a moment there is time for all of it. */
    private fun at(hour: Int, minute: Int = 0): List<String> {
        time = LocalDateTime.of(2026, 3, 4, hour, minute)
        reminders.update()
        return news()
    }

    private fun news(): List<String> {
        Thread.sleep(250)
        return notices.log.toList().also { notices.log.clear() }
    }

    private fun action(id: String, hour: Int) = Action(id, "Tarea $id", store.today, due = store.today, time = LocalTime(hour, 0))

    @Test
    fun `it reminds once at each time, and takes away what is done somewhere else`() {
        store.save(action("a", 9).alsoAt(null, LocalTime(11, 0)))
        store.save(action("b", 9))
        assertTrue(at(8, 59).isEmpty())
        assertEquals(listOf("a: Tarea a, Hora: 9:00 [Hecho]", "b: Tarea b [Hecho]"), at(9).sorted())
        assertTrue(at(9).isEmpty())
        assertTrue(at(9, 1).isEmpty())
        store.complete(store.data.agenda.today(store.today).toDo("b")!!)
        assertEquals(listOf("-b"), news())
        // The computer was asleep.
        assertEquals(listOf("a: Tarea a, Hora: 9:00 [Hecho]"), at(12))
        // The clock goes back an hour, and what has already come does not come again until its time.
        assertTrue(at(10, 30).isEmpty())
    }

    @Test
    fun `what the phone has just done needs no reminder`() {
        store.save(action("a", 9))
        whenBringing = { store.data.agenda.today(store.today).toDo("a")?.let { store.complete(it) } }
        assertTrue(at(9).isEmpty())
    }

    @Test
    fun `what came before opening is not repeated, and off is off`() {
        store.save(action("a", 7))
        assertTrue(at(8, 30).isEmpty())
        store.save(action("b", 9))
        store.remindHere(false)
        assertTrue(at(9).isEmpty())
        store.remindHere(true)
        assertTrue(at(9, 5).isEmpty())
        // Whoever has said no is not reminded after opening again.
        store.remindHere(false)
        store.showAppointments(false)
        AppStore(db) { time.toKotlinLocalDateTime() }.run {
            remindAndShowAppointmentsByDefault()
            assertEquals(false to false, remindsHere to showsAppointments)
        }
    }

    @Test
    fun `its button completes, and touching it asks first`() {
        store.save(action("a", 9))
        store.save(action("b", 9).copy(measures = mapOf("m" to Measure("Energía"))))
        store.save(action("d", 9))
        store.save(action("c", 9).copy(steps = mapOf("s" to Step("Un paso", 0.0))))
        assertEquals(listOf("a: Tarea a [Hecho]", "b: Tarea b", "c: Tarea c", "d: Tarea d [Hecho]"), at(9).sorted())
        notices.onDone("a")
        assertEquals("-a", news().first())
        assertNull(store.data.agenda.today(store.today).toDo("a"))
        notices.onOpen("b")
        assertTrue(news().isEmpty(), "it stays until it is done")
        assertNotNull(store.data.agenda.today(store.today).toDo("b"))
        assertEquals(DesktopReminders.Wanted.Window, reminders.wanted)
        assertNotNull(reminders.noting).onSave(mapOf("m" to 3.0), "")
        assertEquals(listOf("-b"), news())
        assertNull(store.data.agenda.today(store.today).toDo("b"))
        // Without anything to note it does not complete it by itself either.
        notices.onOpen("d")
        news()
        assertNotNull(store.data.agenda.today(store.today).toDo("d"))
        assertNotNull(assertNotNull(reminders.noting).onOpen)()
        assertEquals("d", assertIs<DesktopReminders.Wanted.Action>(reminders.wanted).id)
        notices.onOpen("c")
        news()
        assertEquals("c", assertIs<DesktopReminders.Wanted.Action>(reminders.wanted).id)
        assertNull(reminders.noting)
        // Touched twice, or when it is no longer there.
        notices.onDone("a")
        assertTrue(news().isEmpty())
    }

    @Test
    fun `the computer does not decide the calendars of the others, and hides the ones that they hide`() = runBlocking {
        store.showAppointments(false)
        store.showAppointments(true)
        store.keepOwn()
        assertNull(store.data.settings.appointments)
        val work = CalendarName("trabajo", "Trabajo", "Nextcloud")
        val home = CalendarName("casa", "Casa", "Nextcloud")
        store.meetCalendars { error("Nobody has said anything yet") }
        store.save(store.data.settings.copy(hiddenCalendars = setOf("Trabajo\nana@example.org")))
        store.meetCalendars { emptyList() }
        store.meetCalendars { listOf(work, home) }
        assertEquals(setOf("trabajo"), store.hiddenCalendars)
        // From then on, each one has its own.
        store.showCalendar("trabajo", true, listOf(work, home))
        store.meetCalendars { listOf(work, home) }
        assertTrue(store.hiddenCalendars.isEmpty())
        assertEquals(setOf("Trabajo\nana@example.org"), store.data.settings.hiddenCalendars)
    }

    @Test
    fun `what the person writes is only text for the system`() {
        assertEquals("'Leer \\'Dune\\' \\\\ %s <b>  ñ 🙂'", LinuxNotices.quoted("Leer 'Dune' \\ %s <b>\n\u0007ñ 🙂"))
        assertEquals("'a?'", LinuxNotices.quoted("a\uD83D"))
    }

    @Test
    fun `on Windows what to do goes first, unless it would be cut`() {
        assertEquals("Leer" to "Hora: 16:00", WindowsNotices.lines("Leer", "Hora: 16:00"))
        val long = "Leer ".repeat(20)
        assertEquals("Hora: 16:00" to long, WindowsNotices.lines(long, "Hora: 16:00"))
    }
}
