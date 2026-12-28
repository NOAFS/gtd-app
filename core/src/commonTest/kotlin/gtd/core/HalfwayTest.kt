// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** What is done in the week or month in which a routine changes counts, and what is missing does not. */
class HalfwayTest {
    private val monday = LocalDate(2026, 3, 2)
    private val nextMonday = monday.plusDays(7)

    private fun rule(cadence: Cadence, window: Period = Period.WEEK) = Routine(cadence, window, IfMissed.EXPIRES)
    private val twice = rule(Cadence.Quota(2, Period.WEEK))
    private val five = rule(Cadence.Quota(5, Period.WEEK))
    private val weekly = rule(Cadence.Every(1, Period.WEEK, monday))
    private val mondays = rule(Cadence.Weekdays(setOf(DayOfWeek.MONDAY)), Period.DAY)

    /** On Thursday [old] becomes [new]. */
    private fun changed(old: Routine, new: Routine, vararg records: Record): Snapshot {
        val action = Action(
            "r", "r", monday, routine = mapOf(monday to old, monday.plusDays(3) to new),
            gains = mapOf(monday to Gain(coins = 1, penalty = true)),
        )
        return Snapshot().with(records.toList())
            .with(listOf(action, Settings(coins = true, penalties = true)).associateBy { Kinds.of(it).name to it.id })
    }

    private fun Snapshot.firstWeek() = agenda.results(actions.getValue("r"), monday, nextMonday.minusDays(1), nextMonday).map { it.second }
    private fun Snapshot.coins() = Rewards(this, nextMonday).balance
    private fun Snapshot.missing() = gameDays(nextMonday).filter { it.day < nextMonday }.sumOf { day -> day.counts.values.sumOf { it.planned - it.done } }
    private fun Snapshot.report() = reportOf(monday, nextMonday, DaySharing()).routines.single().result

    @Test fun whatIsMissingInTheWeekOfTheChangeIsNeverAgainstThePerson() {
        val done = Record("1", "r", RecordType.DONE, monday.plusDays(1), 1, monday)
        for ((old, new) in listOf(five to twice, twice to five, twice to mondays, weekly to mondays, weekly to twice)) {
            val nothing = changed(old, new)
            val what = "$old, $new"
            assertEquals(setOf(Result.NEUTRAL), nothing.firstWeek().toSet(), what)
            assertEquals(0, nothing.coins(), what)
            assertEquals(0, nothing.missing(), what)
            assertEquals(DayResult.LEFT_OUT, nothing.report(), what)
            val once = changed(old, new, done)
            assertEquals(0, once.firstWeek().count { it == Result.MISSED }, what)
            assertEquals(1, once.coins(), what)
            assertEquals(0, once.missing(), what)
        }
    }

    @Test fun whatDoesNotChangeTheDaysNorTheTimesIsTheSameRoutine() {
        val same = changed(weekly, weekly.copy(ifMissed = IfMissed.WAITS))
        assertEquals(listOf(Result.MISSED), same.firstWeek())
        assertEquals(DayResult.MISSED, same.report())
    }

    @Test fun theNextWeekCountsAsAlways() {
        val action = changed(five, twice).actions.getValue("r")
        val week = action.occasions(nextMonday, nextMonday).single()
        assertEquals(2 to false, week.times to week.excused)
    }
}
