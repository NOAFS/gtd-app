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
}
