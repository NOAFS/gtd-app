// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

class NextTimeTest {
    /** A Monday. */
    private val monday = LocalDate(2026, 3, 2)

    private fun action(cadence: Cadence, window: Period = Period.DAY, ifMissed: IfMissed = IfMissed.WAITS, direction: Direction = Direction.DO, status: Timeline<Status> = emptyMap()) =
        Action("a", "a", monday, routine = mapOf(monday to Routine(cadence, window, ifMissed, direction)), status = status)

    private fun Action.next(day: LocalDate, vararg records: Record) = Agenda(listOf(this), RecordBook.of(records.toList())).nextTime(this, day)

    @Test fun itIsTodayAndThenTheNextDay() {
        val daily = action(Cadence.Every(1, Period.DAY, monday))
        assertEquals(monday, daily.next(monday)?.day)
        assertEquals(monday.plusDays(1), daily.next(monday, Record("r", "a", RecordType.DONE, monday, 1, monday))?.day)
    }

    @Test fun severalTimesAWeekAreCounted() {
        val quota = action(Cadence.Quota(2, Period.WEEK))
        val once = Record("1", "a", RecordType.DONE, monday, 1, monday)
        val twice = Record("2", "a", RecordType.DONE, monday.plusDays(1), 2, monday)
        assertEquals(monday.plusDays(6) to 1, quota.next(monday)?.run { day to number })
        assertEquals(monday.plusDays(6) to 2, quota.next(monday, once)?.run { day to number })
        assertEquals(monday.plusDays(13) to 1, quota.next(monday.plusDays(1), once, twice)?.run { day to number })
    }

    @Test fun whatIsAvoidedOrPausedHasNone() {
        val daily = Cadence.Every(1, Period.DAY, monday)
        assertNull(action(daily, direction = Direction.AVOID).next(monday))
        assertNull(action(daily, status = mapOf(monday to Status.PAUSED)).next(monday))
        assertNull(action(Cadence.Every(1, Period.MONTH, monday), status = mapOf(monday to Status.PAUSED)).next(monday))
        assertNull(action(Cadence.AfterLast(3, Period.DAY, monday), status = mapOf(monday to Status.CLOSED)).next(monday))
        // A pause with an end, such as a rest.
        assertEquals(monday.plusDays(5), action(daily, status = mapOf(monday to Status.PAUSED, monday.plusDays(5) to Status.ACTIVE)).next(monday)?.day)
        assertNull(Action("a", "a", monday).next(monday))
    }

    @Test fun whatWasLeftForAnotherDayComesThen() {
        val weekly = action(Cadence.Weekdays(setOf(DayOfWeek.MONDAY)))
        val left = Record("1", "a", RecordType.POSTPONED, monday, 1, monday, postponedTo = monday.plusDays(2))
        assertEquals(monday to monday.plusDays(2), weekly.next(monday, left)?.run { occasion.start to day })
    }

    /** It is what Today will ask for first, if nothing changes until then. */
    @Test fun itIsWhatTodayWillAskFor() {
        for (seed in 1..400) {
            val random = Random(seed)
            val cadence = when (random.nextInt(4)) {
                0 -> Cadence.Weekdays(DayOfWeek.entries.shuffled(random).take(1 + random.nextInt(3)).toSet())
                1 -> Cadence.Every(1 + random.nextInt(4), Period.entries.random(random), monday.plusDays(random.nextInt(10)))
                2 -> Cadence.AfterLast(1 + random.nextInt(9), Period.DAY, monday.plusDays(random.nextInt(5)))
                else -> Cadence.Quota(1 + random.nextInt(3), listOf(Period.WEEK, Period.MONTH).random(random))
            }
            val several = cadence is Cadence.Weekdays && cadence.days.size > 1
            val routine = action(
                cadence, if (several) Period.DAY else Period.entries.random(random),
                if (cadence is Cadence.AfterLast) IfMissed.WAITS else IfMissed.entries.random(random),
            ).copy(variants = Variants(listOf("A", "B", "C"), VariantRule.InOrder))
            var book = RecordBook.EMPTY
            for (n in 0 until 30) {
                val day = monday.plusDays(n)
                val agenda = Agenda(listOf(routine), book)
                val (asked, on) = (0..150).firstNotNullOf { ahead -> day.plusDays(ahead).let { d -> agenda.today(d).pending.firstOrNull()?.let { it to d } } }
                val next = agenda.nextTime(routine, day)
                // On the day it was done, the rest of its times are for another day, and so is the variant.
                assertEquals(listOf(asked.occasion?.start, asked.doneTimes + 1, asked.variant), next?.run { listOf(occasion.start, number, variant) }, "seed $seed, $day, asked on $on, $cadence")
                if (on == day && random.nextInt(3) > 0) {
                    val type = listOf(RecordType.DONE, RecordType.DONE, RecordType.SKIPPED, RecordType.POSTPONED).random(random)
                    val to = if (type == RecordType.POSTPONED) day.plusDays(1 + random.nextInt(3)) else null
                    book += listOf(Record("r$n", "a", type, day, n.toLong(), asked.occasion?.start, to, asked.variant))
                }
            }
        }
    }
}
