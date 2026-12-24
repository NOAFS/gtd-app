// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WiderReviewTest {
    private val start = LocalDate(2026, 1, 1)
    private fun of(vararg entities: Entity) = Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it })
    private fun closing(day: LocalDate, horizon: Horizon) = Review(of(), day).closing(horizon)

    @Test fun theWeekThatEndsAfterTheMonthClosesIt() {
        // The last Sunday of March is the 29th, and April starts on Wednesday.
        assertEquals(LocalDate(2026, 2, 1), closing(LocalDate(2026, 3, 29), Horizon.MONTH))
        assertEquals(LocalDate(2026, 2, 1), closing(LocalDate(2026, 4, 2), Horizon.MONTH))
        assertEquals(LocalDate(2026, 3, 1), closing(LocalDate(2026, 4, 5), Horizon.MONTH))
        // The 31st of May is a Sunday, so that same day closes May.
        assertEquals(LocalDate(2026, 5, 1), closing(LocalDate(2026, 5, 31), Horizon.MONTH))
        assertEquals(LocalDate(2025, 1, 1), closing(LocalDate(2026, 12, 27), Horizon.YEAR))
        assertEquals(LocalDate(2026, 1, 1), closing(LocalDate(2027, 1, 3), Horizon.YEAR))
    }

    @Test fun aMonthIsOnlyDueIfThereWasSomethingInIt() {
        val day = LocalDate(2026, 4, 5)
        assertFalse(Review(of(Action("a", "a", LocalDate(2026, 4, 2))), day).isDue(Horizon.MONTH))
        val action = Action("a", "a", LocalDate(2026, 3, 20))
        assertTrue(Review(of(action), day).isDue(Horizon.MONTH))
        assertFalse(Review(of(action, Plan("month-2026-03-01", reviewed = day)), day).isDue(Horizon.MONTH))
    }

    @Test fun lessonsOfTheWeeksReachTheMonth() {
        val now = of(
            Plan("week-2026-02-23", learned = "march, it ends on the 1st"), Plan("week-2026-03-09", learned = "second"),
            Plan("week-2026-03-30", learned = "april"), Plan("week-2026-03-16"),
        )
        assertEquals(listOf("march, it ends on the 1st", "second"), Review(now, LocalDate(2026, 4, 5)).lessons(Horizon.MONTH).map { it.second })
    }

    @Test fun patternsNeedFourPlans() {
        fun plan(week: Int, good: Int) = Plan(
            "week-${LocalDate(2026, 1, 5).plusDays(7 * week)}", reviewed = start,
            outcomes = (0 until 3).associate { "$it" to Outcome("o", achieved = it < good, reason = Reason.NO_TIME.takeIf { _ -> it >= good }) },
        )
        assertNull(Review(of(plan(0, 2), plan(1, 2), plan(2, 2)), LocalDate(2026, 3, 1)).pattern(Horizon.WEEK))
        val pattern = Review(of(plan(0, 2), plan(1, 2), plan(2, 1), plan(3, 1)), LocalDate(2026, 3, 1)).pattern(Horizon.WEEK)
        assertEquals(Pattern(4, 3.0, 1.5, Reason.NO_TIME, 6, 6), pattern)
    }

    @Test fun whatHelpsAGoal() {
        val goal = Goal("g", "g", start, milestones = mapOf("m" to Milestone("m", start, checkOn = LocalDate(2026, 6, 1))))
        val now = of(
            goal, Goal("vague", "vague", start), Goal("paused", "paused", start, status = mapOf(start to Status.PAUSED)),
            Project("p", "p", start, goals = membersOf("g")), Action("a", "a", start, place = "p"),
            Action("b", "b", start, goals = membersOf("g")), Action("c", "c", start),
        ).with(listOf("a", "b", "c").map { Record("r$it", it, RecordType.DONE, start.plusDays(5), 1) })
        val review = Review(now, LocalDate(2026, 2, 1))
        assertEquals(2 to 2, review.helped(goal, start, LocalDate(2026, 1, 31)))
        assertEquals(listOf("g", "vague"), review.goals.map { it.id })
    }

    // The optional layer

    private val day = LocalDate(2026, 3, 11)
    private fun daily(id: String, ifMissed: IfMissed, gain: Gain, direction: Direction = Direction.DO) = Action(
        id, id, start, gains = mapOf(LocalDate(2026, 3, 1) to gain),
        routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start), ifMissed = ifMissed, direction = direction)),
    )
    private fun record(id: String, day: Int, type: RecordType = RecordType.DONE) =
        Record("$id$day$type", id, type, LocalDate(2026, 3, day), day.toLong(), LocalDate(2026, 3, day))
    private val gain = Gain(mapOf("strength" to 2), coins = 5, penalty = true)

    @Test fun whatWasEarnedDoesNotChange() {
        val action = daily("a", IfMissed.EXPIRES, gain).copy(gains = mapOf(LocalDate(2026, 3, 1) to gain, LocalDate(2026, 3, 5) to Gain(coins = 1)))
        val now = of(action, Purchase("x", "Cinema", 4, day)).with(
            listOf(record("a", 2), record("a", 2).copy(id = "other phone"), record("a", 6), record("a", 7).copy(day = LocalDate(2026, 2, 7))),
        )
        val rewards = Rewards(now, day)
        assertEquals(5 + 1 - 4, rewards.balance)
        assertEquals(mapOf("strength" to 2), rewards.totals())
        assertEquals(emptyMap(), rewards.totals(from = LocalDate(2026, 3, 6)))
        assertEquals(listOf(action.name to 2), rewards.sources("strength"))
    }

    @Test fun deletingKeepsWhatWasEarned() {
        val action = daily("a", IfMissed.EXPIRES, gain)
        val now = of(action, Purchase("x", "Cinema", 4, day)).with(listOf(record("a", 2), record("a", 6)))
        val kept = Rewards(now, day).toKeep(action)!!
        val without = now.with(mapOf(("action" to "a") to null, ("kept" to "a") to kept))
        fun check(rewards: Rewards) {
            assertEquals(6, rewards.balance)
            assertEquals(mapOf("strength" to 4), rewards.totals())
            assertEquals(mapOf("strength" to 2), rewards.totals(from = LocalDate(2026, 3, 6)))
            assertEquals(listOf("a" to 4), rewards.sources("strength"))
        }
        check(Rewards(without, day))
        // Back from the bin, it counts once.
        check(Rewards(without.with(mapOf(("action" to "a") to action)), day))
        assertNull(Rewards(of(action), day).toKeep(action))
    }

    @Test fun penaltiesOnlyWhenSwitchedOnAndOnlyOnce() {
        val habit = daily("habit", IfMissed.EXPIRES, gain)
        val done = listOf(record("habit", 1), record("habit", 2, RecordType.SKIPPED), record("habit", 3))
        fun balance(settings: Settings, vararg actions: Action, records: List<Record> = done) =
            Rewards(of(settings, *actions).with(records), LocalDate(2026, 3, 6)).balance
        assertEquals(10, balance(Settings(), habit))
        // The 4th and the 5th were missed. The 2nd was skipped on purpose.
        assertEquals(0, balance(Settings(penalties = true), habit))
        assertEquals(10, balance(Settings(penalties = true), daily("habit", IfMissed.EXPIRES, gain.copy(penalty = false))))
        // What waits is late once, not every day.
        assertEquals(-5, balance(Settings(penalties = true), daily("task", IfMissed.WAITS, gain), records = emptyList()))
        val once = Action("once", "once", start, due = LocalDate(2026, 3, 3), gains = mapOf(start to gain))
        assertEquals(-5, balance(Settings(penalties = true), once, records = emptyList()))
        assertEquals(0, balance(Settings(penalties = true), once, records = listOf(record("once", 4))))
        assertEquals(5, balance(Settings(penalties = true), once, records = listOf(record("once", 3))))
        assertEquals(0, balance(Settings(penalties = true), once, records = listOf(record("once", 2, RecordType.POSTPONED))))
        // Some progress on that day is enough.
        val advanced = of(Settings(penalties = true), once, DayChoice("2026-03-03", "once", advanced = membersOf("once")))
        assertEquals(0, Rewards(advanced, LocalDate(2026, 3, 6)).balance)
    }

    @Test fun avoidingGivesAndHappeningTakes() {
        val sweets = daily("s", IfMissed.EXPIRES, Gain(mapOf("health" to 1)), Direction.AVOID)
        val now = of(sweets).with(listOf(record("s", 2, RecordType.HAPPENED), record("s", 2, RecordType.HAPPENED).copy(id = "again")))
        // The 1st, 3rd and 4th were overcome, and the 2nd it happened twice.
        assertEquals(mapOf("health" to 1), Rewards(now, LocalDate(2026, 3, 5)).totals())
    }

    @Test fun aPausedPlaceTakesNothingAway() {
        val habit = daily("habit", IfMissed.EXPIRES, gain).copy(place = "area")
        val area = Area("area", "area", status = mapOf(start to Status.PAUSED))
        val rewards = Rewards(of(Settings(penalties = true), habit, area), day)
        assertEquals(0, rewards.balance)
        assertNull(rewards.toKeep(habit))
    }
}
