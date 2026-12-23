// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.DayOfWeek.FRIDAY
import kotlinx.datetime.DayOfWeek.MONDAY
import kotlinx.datetime.DayOfWeek.SATURDAY
import kotlinx.datetime.DayOfWeek.SUNDAY
import kotlinx.datetime.DayOfWeek.WEDNESDAY
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** A household with 31 routines, checked by hand against another task manager. */
class FullWeekTest {
    private val start = LocalDate(2026, 9, 1)
    private val workdays = DayOfWeek.entries.toSet() - setOf(SATURDAY, SUNDAY)

    private fun many(n: Int, name: String, routine: Routine) =
        (1..n).map { Action("$name$it", name, start, routine = mapOf(start to routine)) }

    private fun habit(cadence: Cadence, window: Period = Period.DAY, direction: Direction = Direction.DO) =
        Routine(cadence, window, IfMissed.EXPIRES, direction)

    private fun on(vararg days: DayOfWeek) = habit(Cadence.Weekdays(days.toSet()))
    private fun weeks(n: Int, monday: LocalDate) = habit(Cadence.Every(n, Period.WEEK, monday), Period.WEEK)

    private val daily = Cadence.Every(1, Period.DAY, start)
    private val actions =
        many(11, "daily", habit(daily)) +
            many(2, "avoid", habit(daily, direction = Direction.AVOID)) +
            many(7, "workday", habit(Cadence.Weekdays(workdays))) +
            many(1, "not on Sunday", on(*(workdays + SATURDAY).toTypedArray())) +
            many(2, "Mon Wed Fri", on(MONDAY, WEDNESDAY, FRIDAY)) +
            many(1, "Mon Wed Sat Sun", on(MONDAY, WEDNESDAY, SATURDAY, SUNDAY)) +
            many(1, "every 3 days", habit(Cadence.Every(3, Period.DAY, LocalDate(2026, 11, 20)))) +
            many(2, "weekly", habit(Cadence.Quota(1, Period.WEEK), Period.WEEK)) +
            many(2, "fortnight A", weeks(2, LocalDate(2026, 11, 30))) +
            many(1, "fortnight B", weeks(2, LocalDate(2026, 11, 23))) +
            many(1, "every 3 weeks", weeks(3, LocalDate(2026, 9, 28)))

    private fun namesOn(day: LocalDate) =
        Agenda(actions, RecordBook.EMPTY).today(day).pending.groupingBy { it.action.name }.eachCount()

    @Test fun thereAre31() = assertEquals(31, actions.size)

    @Test fun wednesday() {
        val day = LocalDate(2026, 12, 23)
        assertEquals(
            mapOf(
                "daily" to 11, "workday" to 7, "not on Sunday" to 1, "Mon Wed Fri" to 2, "Mon Wed Sat Sun" to 1,
                "every 3 days" to 1, "weekly" to 2, "fortnight B" to 1, "every 3 weeks" to 1,
            ),
            namesOn(day),
        )
        assertEquals(2, Agenda(actions, RecordBook.EMPTY).today(day).avoid.size)
    }

    @Test fun sundayOfTheSameWeek() = assertEquals(
        mapOf("daily" to 11, "Mon Wed Sat Sun" to 1, "weekly" to 2, "fortnight B" to 1, "every 3 weeks" to 1),
        namesOn(LocalDate(2026, 12, 27)),
    )

    @Test fun theFortnightsAlternate() {
        assertEquals(setOf("fortnight A"), fortnights(LocalDate(2026, 12, 29)))
        assertEquals(setOf("fortnight B"), fortnights(LocalDate(2027, 1, 7)))
    }

    private fun fortnights(day: LocalDate) = namesOn(day).keys.filter { it.startsWith("fortnight") }.toSet()
}
