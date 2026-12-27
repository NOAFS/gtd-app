// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class StatsTest {
    private val monday = LocalDate(2026, 3, 2)
    private val sunday = LocalDate(2026, 3, 8)
    private var n = 0L

    private fun of(vararg entities: Entity) = Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it })
    private fun habit(id: String, place: String? = null, minutes: Int? = null) = Action(
        id, id, monday, place = place, minutes = minutes,
        routine = mapOf(monday to Routine(Cadence.Every(1, Period.DAY, monday), ifMissed = IfMissed.EXPIRES)),
    )
    private fun did(action: String, day: LocalDate, occasion: LocalDate? = day, type: RecordType = RecordType.DONE) =
        Record("r${++n}", action, type, day, n, occasion)

    private val sample = of(
        Area("home", "Home"), Area("garden", "Garden", parent = "home"), Project("shed", "Shed", monday, "garden"),
        habit("water", "garden", 10), habit("read"), Action("paint", "paint", monday, place = "shed", minutes = 60),
    ).with(
        listOf(
            // Both phones noted it.
            did("water", monday), did("water", monday), did("water", monday.plusDays(1)), did("water", monday.plusDays(2), type = RecordType.SKIPPED),
            did("read", monday), did("paint", monday, null), did("gone", monday, null), did("water", sunday.plusDays(1)),
        ),
    )

    @Test fun whatWasDoneIsCountedOnce() {
        val stats = Stats(sample, monday, sunday, sunday.plusDays(1))
        assertEquals(5, stats.times)
        assertEquals(1, stats.finished)
        assertEquals(80, stats.minutes)
        assertEquals(2, stats.withoutEstimate)
    }

    @Test fun aSmallerAreaCountsForTheOneItIsIn() {
        val areas = Stats(sample, monday, sunday, sunday.plusDays(1)).areas
        assertEquals(listOf("home" to 3, null to 2), areas.map { it.area?.id to it.times })
        assertEquals(80, areas.first().minutes)
    }

    @Test fun anAreaTellsWhatAddedToIt() {
        fun shares(now: Snapshot, area: String?) = Stats(now, monday, sunday, sunday.plusDays(1)).actionsOf(area).map { listOf(it.action?.id, it.name, it.times, it.minutes) }
        assertEquals(listOf(listOf("paint", "paint", 1, 60), listOf("water", "water", 2, 20)), shares(sample, "home"))
        assertEquals(listOf(listOf(null, "", 1, null), listOf("read", "read", 1, null)), shares(sample, null))
        // What was deleted still adds up, under one name if it has none.
        val kept = listOf("paint", "water").map { Rewards(sample, sunday).toKeep(sample.actions.getValue(it))!! }
        val without = sample.with(kept.associate { ("action" to it.id) to null } + kept.associateBy { "kept" to it.id })
        assertEquals(listOf(listOf(null, "", 3, 80)), shares(without, "home"))
        assertEquals(emptyList(), shares(sample, "garden"))
    }

    @Test fun deletingWhatWasDoneChangesNothing() {
        fun seen(now: Snapshot) = Stats(now, monday, sunday, sunday.plusDays(1)).run { listOf(times, finished, minutes, withoutEstimate, areas) }
        fun Snapshot.without(vararg ids: String): Snapshot {
            val kept = ids.map { Rewards(this, sunday).toKeep(actions.getValue(it))!! }
            return with(ids.associate { ("action" to it) to null } + kept.associateBy { "kept" to it.id })
        }
        assertEquals(seen(sample), seen(sample.without("paint", "water")))
        // The name of what gave nothing is not needed, so it goes away with it.
        assertEquals("", Rewards(sample, sunday).toKeep(sample.actions.getValue("paint"))!!.name)
        // Its project can go too.
        assertEquals(seen(sample), seen(sample.without("paint").with(mapOf(("project" to "shed") to null))))
    }

    @Test fun whatWasLeftOutOrIsStillToComeDoesNotCountAgainst() {
        val water = Stats(sample, monday, sunday, monday.plusDays(4)).routines.single { it.action.id == "water" }
        assertEquals(2 to 3, water.consistency.fulfilled to water.total)
    }

    @Test fun nothingAtAllIsNotAProblem() {
        val stats = Stats(of(), monday, sunday, sunday)
        assertEquals(0, stats.times)
        assertEquals(emptyList(), stats.areas)
        assertEquals(emptyList(), stats.routines)
    }

    private fun compared(now: Snapshot, today: LocalDate, horizon: Horizon = Horizon.WEEK, on: LocalDate = today) = Comparison(now, horizon, horizon.start(on), today)
    private fun Comparison.days() = (listOf(shown) + before).map { it.start to it.end }

    @Test fun whatHasNotEndedIsComparedUntilTheSameDay() {
        val now = of(habit("read")).with((0..400).map { did("read", LocalDate(2025, 1, 1).plusDays(it)) })
        val wednesday = LocalDate(2026, 1, 28)
        assertEquals(listOf(26 to 28, 19 to 21, 12 to 14, 5 to 7), compared(now, wednesday).days().map { it.first.day to it.second.day })
        assertEquals(listOf(3, 3, 3, 3), compared(now, wednesday).run { listOf(shown) + before }.map { it.stats.times })
        // Once it ends, whole ones are compared, and so are the ones that ended before.
        val whole = compared(now, wednesday, on = LocalDate(2026, 1, 20))
        assertEquals(false, whole.isPartial)
        assertEquals(LocalDate(2026, 1, 25), whole.shown.end)
        assertEquals(LocalDate(2026, 1, 18), whole.before.first().end)
        assertEquals(false, compared(now, LocalDate(2026, 2, 1)).isPartial)
        // The last days that a shorter month does not have.
        assertEquals(listOf(30, 28, 30, 30), compared(now, LocalDate(2026, 3, 30), Horizon.MONTH).days().map { it.second.day })
        assertEquals(listOf(31, 28, 31, 31), compared(now, LocalDate(2026, 3, 31), Horizon.MONTH).days().map { it.second.day })
        assertEquals(listOf(LocalDate(2028, 2, 29), LocalDate(2027, 2, 28)), compared(now, LocalDate(2028, 2, 29), Horizon.YEAR).days().map { it.second }.take(2))
    }

    @Test fun beforeTheFirstThingThereIsNothingToCompareWith() {
        assertEquals(emptyList(), compared(of(), sunday).before)
        assertEquals(emptyList(), compared(sample, sunday).before)
        assertEquals(listOf(monday), compared(sample, sunday.plusDays(1)).before.map { it.start })
        // It began later that week than what is compared.
        val now = of(habit("read")).with(listOf(did("read", monday.plusDays(4))))
        assertEquals(emptyList(), compared(now, monday.plusDays(8)).before)
        assertEquals(1, compared(now, monday.plusDays(11)).before.size)
    }

    @Test fun eachImportanceIsCountedApart() {
        val now = of(habit("a").copy(importance = Importance.ESSENTIAL), habit("b").copy(importance = Importance.IMPROVEMENT, minutes = 5))
            .with(listOf(did("a", monday), did("b", monday), did("b", monday.plusDays(1)), did("gone", monday)))
        fun Snapshot.stats() = Stats(this, monday, sunday, sunday)
        assertEquals(listOf(Importance.ESSENTIAL to 1, Importance.IMPROVEMENT to 2, null to 1), now.stats().levels.map { it.importance to it.times })
        assertEquals(listOf("b" to 10), now.stats().actionsAt(Importance.IMPROVEMENT).map { it.name to it.minutes })
        // Deleting it does not change of which importance it was.
        val kept = Rewards(now, sunday).toKeep(now.actions.getValue("b"))!!
        assertEquals(now.stats().levels, now.with(mapOf(("action" to "b") to null, ("kept" to "b") to kept)).stats().levels)
    }

    @Test fun anAreaIsComparedWithAllThePeriodsBefore() {
        fun done(action: String, vararg times: Int) = times.flatMapIndexed { week, n -> (0 until n).map { did(action, monday.plusDays(7 * week + it)) } }
        val areas = arrayOf(Area("a", "A"), Area("b", "B"), Area("c", "C"), Area("d", "D"), Area("e", "E", status = mapOf(monday to Status.PAUSED)))
        val now = of(*areas, habit("x", "a"), habit("y", "b"), habit("z", "c"))
            .with(done("x", 1, 3, 2, 4) + done("y", 1, 3, 2, 2) + done("z", 1, 3, 2, 0))
        val last = compared(now, monday.plusDays(27))
        assertEquals(listOf("a" to 1, "b" to 0, "c" to -1), last.areas.map { it.area?.id to last.changeOf(it) })
        assertEquals(listOf(2, 3, 1), last.areas.first().before)
        assertEquals(listOf("d"), last.untouched.map { it.id })

        // A week of rest does not say how much is usual.
        fun resting(from: Int, to: Int) = now.with(mapOf(("settings" to Settings.ID) to Settings(rests = mapOf(monday.plusDays(from) to Rest.EVERYTHING, monday.plusDays(to) to Rest.NONE))))
        val afterRest = compared(resting(0, 7), monday.plusDays(27))
        assertEquals(listOf(0, 0, 7), afterRest.before.map { it.restDays })
        assertEquals(listOf(1, 0, -1), afterRest.areas.map(afterRest::changeOf))
        val without = compared(resting(0, 21), monday.plusDays(27))
        assertEquals(listOf(null, null, null), without.areas.map(without::changeOf))
        val inRest = compared(resting(21, 25), monday.plusDays(27))
        assertEquals(4, inRest.shown.restDays)
        assertEquals(listOf(null, null, null), inRest.areas.map(inRest::changeOf))
    }

    @Test fun whatWasEarnedIsCountedInItsPeriod() {
        val now = of(habit("read").copy(gains = mapOf(monday to Gain(mapOf("x" to 2), 3)))).with(listOf(did("read", monday), did("read", sunday), did("read", sunday.plusDays(1))))
        val rewards = Rewards(now, sunday.plusDays(1))
        assertEquals(mapOf("x" to 4), rewards.totals(monday, sunday))
        assertEquals(6, rewards.coins(monday, sunday))
        assertEquals(3, rewards.coins(sunday.plusDays(1), sunday.plusDays(7)))
    }
}
