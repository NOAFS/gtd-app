// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import gtd.core.Action
import gtd.core.Cadence
import gtd.core.Period
import gtd.core.Routine
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class CalendarTest : PhoneTest() {
    private val opened = ArrayList<LocalDate>()

    private inner class Phone(val isAllowed: Boolean = true) : Platform.Bare() {
        override val calendar = object : PhoneCalendar {
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { onAnswer(isAllowed) }
            override suspend fun calendars() = listOf(CalendarName("1", "Personal", "yo"), CalendarName("2", "Cumpleaños", "yo"))
            override suspend fun appointments(day: LocalDate, without: Set<String>) = when (day) {
                LocalDate(2026, 3, 14) -> listOf(
                    Appointment("Dentista", LocalTime(10, 0), LocalTime(10, 45), "Personal"),
                    Appointment("Cumple de Ana", null, null, "Cumpleaños"),
                ).filter { it.calendar == "Personal" || "2" !in without }
                LocalDate(2026, 4, 3) -> listOf(Appointment("Concierto", LocalTime(21, 0), null, "Personal"))
                else -> emptyList()
            }
            override fun open(day: LocalDate) { opened += day }
        }
    }

    private fun dated() {
        sample()
        db.write {
            put(Action("tren", "Tren a Bilbao", start, due = LocalDate(2026, 3, 14), time = LocalTime(8, 15)))
            put(Action("billete", "Imprimir el billete", start, due = LocalDate(2026, 3, 14)))
            put(Action("itv", "Pasar la ITV", start, due = LocalDate(2026, 6, 1)))
            put(Action("alquiler", "Pagar el alquiler", start, routine = mapOf(start to Routine(Cadence.Every(1, Period.WEEK, LocalDate(2026, 3, 12))))))
        }
    }

    private fun ComposeUiTest.day(name: String) = onNode(hasContentDescription(name, substring = true, ignoreCase = true))
    private fun ComposeUiTest.list() = onNode(hasScrollToIndexAction())

    @Test fun theMonthAndWhatComesFromADayOn() {
        dated()
        phone {
            touch("Calendario")
            shot("calendar")
            onNodeWithText("Marzo").assertExists()
            day("Miércoles, 11 de marzo, hoy, 2 tareas").assertIsSelected()
            onNodeWithText("Hoy, miércoles, 11 de marzo").assertExists()
            list().performScrollToNode(hasText("Pasar la ITV"))
            onAllNodesWithText("Meditar").fetchSemanticsNodes().let { assertEquals(0, it.size) }
            day("Sábado, 14 de marzo, 2 tareas").performClick()
            shot("calendar-day")
            onNodeWithText("Tren a Bilbao").assertExists()
            touch("Tren a Bilbao")
            onNodeWithText("8:15").assertExists()
            // It comes back to the same day, and what is noted there is for that day.
            runOnIdle { nav.back() }
            day("Sábado, 14 de marzo").assertIsSelected()
            touchIcon("Capturar")
            onNodeWithText("sábado", substring = true, ignoreCase = true).assertExists()
            runOnIdle { nav.back() }
            touch("Calendario")
            assertNull(nav.calendarDay)
        }
    }

    @Test fun whatWasDoneIsOnItsDay() {
        dated()
        phone {
            runOnIdle { store.completeFor(LocalDate(2026, 3, 10), "Pagar"); nav.open(Tab.CALENDAR) }
            day("Martes, 10 de marzo, 1 tarea").performClick()
            onNodeWithText("hecha").assertExists()
            touch("Martes, 10 de marzo")
            runOnIdle { assertEquals(Tab.TODAY to LocalDate(2026, 3, 10), nav.tab to store.shownDay) }
        }
    }

    @Test fun appointmentsAreShownOrNotApartFromToday() {
        dated()
        phone(platform = Phone()) {
            touch("Calendario")
            day("Sábado, 14 de marzo, 2 tareas").performClick()
            onNodeWithText("Dentista").assertDoesNotExist()
            touch("Citas")
            waitForIdle()
            shot("calendar-appointments")
            day("Sábado, 14 de marzo, 2 tareas, 2 citas").assertIsSelected()
            onNodeWithText("10:00 – 10:45 · Personal").assertExists()
            assertFalse(store.showsAppointments)
            touch("Dentista")
            assertEquals(listOf(LocalDate(2026, 3, 14)), opened)
            touch("Calendarios")
            touch("Cumpleaños")
            touch("Listo")
            waitForIdle()
            onNodeWithText("Cumple de Ana").assertDoesNotExist()
            touch("Tareas")
            waitForIdle()
            shot("calendar-without-tasks")
            day("Sábado, 14 de marzo, 1 cita").assertIsSelected()
            onNodeWithText("Tren a Bilbao").assertDoesNotExist()
            onNodeWithText("Más adelante").assertDoesNotExist()
            touch("Citas")
            onNodeWithText("Dentista").assertDoesNotExist()
            onNodeWithText("Las tareas y las citas están ocultas.").assertExists()
            // It is remembered, and one touch brings them back.
            assertFalse(AppStore(db) { time }.showsTasksInCalendar)
            touch("Tareas")
            onNodeWithText("Tren a Bilbao").assertExists()
        }
    }

    @Test fun withoutPermissionItSaysWhatIsMissing() {
        sample()
        phone(platform = Phone(isAllowed = false)) {
            runOnIdle { nav.open(Tab.CALENDAR) }
            touch("Citas")
            onNodeWithText("Falta el permiso", substring = true).assertExists()
            assertFalse(store.showsAppointmentsInCalendar)
        }
    }

    @Test fun goingDownLeavesTheWeek() {
        dated()
        phone {
            touch("Calendario")
            day("Domingo, 1 de marzo").assertExists()
            list().performTouchInput { swipeUp() }
            waitForIdle()
            shot("calendar-week")
            day("Domingo, 1 de marzo").assertDoesNotExist()
            touchIcon("Semana siguiente")
            assertEquals(LocalDate(2026, 3, 18), nav.calendarDay)
            list().performTouchInput { swipeDown() }
            waitForIdle()
            day("Domingo, 1 de marzo").assertExists()
            touchIcon("Ver solo la semana")
            day("Domingo, 1 de marzo").assertDoesNotExist()
        }
    }

    @Test fun goingToOtherMonths() {
        dated()
        phone(platform = Phone()) {
            runOnIdle { store.showAppointmentsInCalendar(true); nav.open(Tab.CALENDAR) }
            day("Miércoles, 18 de marzo").performTouchInput { swipeLeft(startX = center.x + 200f, endX = center.x - 200f) }
            waitForIdle()
            onNodeWithText("Abril").assertExists()
            day("Viernes, 3 de abril, 1 cita").assertExists()
            repeat(9) { touchIcon("Mes siguiente") }
            onNodeWithText("Enero 2027").assertExists()
            repeat(10) { touchIcon("Mes anterior") }
            // Back in the present month, the chosen day is today.
            assertEquals(store.today, nav.calendarDay)
        }
    }
}
