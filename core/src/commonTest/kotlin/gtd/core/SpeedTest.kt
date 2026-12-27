// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/**
 * What is computed at each touch, with five years of daily use. The limits are wide, because the
 * machine that runs the tests varies: they are there to notice something that grows out of hand.
 */
class SpeedTest {
    private val start = LocalDate(2022, 1, 3)
    private val today = start.plus(5 * 365, DateTimeUnit.DAY)

    private fun used(): Snapshot {
        val cadences = listOf(
            Cadence.Every(1, Period.DAY, start), Cadence.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
            Cadence.Quota(3, Period.WEEK), Cadence.AfterLast(10, Period.DAY, start),
        )
        val actions = List(60) { n ->
            val routine = Routine(cadences[n % 4], ifMissed = if (n % 8 < 3) IfMissed.EXPIRES else IfMissed.WAITS)
            Action("a$n", "Action $n", start, routine = mapOf(start to routine), gains = mapOf(start to Gain(mapOf("x" to 1), 1)))
        }
        val records = actions.flatMap { action ->
            val days = if ((action.routine.values.first().cadence as? Cadence.AfterLast) != null) {
                (0..5 * 365 step 10).map { start.plus(it, DateTimeUnit.DAY) }.map { it to null }
            } else {
                action.occasions(start, today).filterIndexed { i, _ -> i % 9 != 0 }.map { it.start to it.start }
            }
            days.map { (day, occasion) -> Record("${action.id} $day", action.id, RecordType.DONE, day, day.toEpochDays(), occasion) }
        }
        return Snapshot().with(actions.associateBy { "action" to it.id } + (("settings" to Settings.ID) to Settings(penalties = true)))
            .with(records)
    }

    private fun best(work: () -> Unit): Duration = (1..5).minOf { measureTime(work) }

    @Test fun fiveYearsStayFast() {
        val data = used()
        val times = mapOf(
            // Something new each time, because the same day is only worked out once.
            "today" to best { data.with(mapOf(("tag" to "t") to Tag("t", "Tag"))).agenda.today(today) },
            "one more record" to best {
                data.with(listOf(Record("new", "a0", RecordType.DONE, today, Long.MAX_VALUE, today))).agenda.today(today)
            },
            "statistics of a year" to best { Stats(data, today.plus(-364, DateTimeUnit.DAY), today, today).run { times; areas; routines } },
            "comparison of four years" to best { Comparison(data, Horizon.YEAR, Horizon.YEAR.start(today), today).run { areas; untouched } },
            "rewards" to best { Rewards(data, today).run { balance; totals() } },
        )
        println("Speed with ${data.records.all.count()} records: $times")
        assertTrue(times.values.all { it < 250.milliseconds }, "$times")
    }
}
