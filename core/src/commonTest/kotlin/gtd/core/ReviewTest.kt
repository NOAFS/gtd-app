// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReviewTest {
    private val monday = LocalDate(2026, 3, 2)
    private val sunday = LocalDate(2026, 3, 8)
    private val start = LocalDate(2026, 1, 1)
    private fun of(vararg entities: Entity) =
        Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it })

    private fun habit(id: String, place: String? = null, minutes: Int? = null) = Action(
        id, id, start, place = place, minutes = minutes,
        routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start), ifMissed = IfMissed.EXPIRES)),
    )

    @Test fun aLateReviewStillClosesTheWeekThatEnded() {
        assertEquals(monday, Review(of(), sunday).closingWeek)
        assertEquals(monday, Review(of(), sunday.plusDays(2)).closingWeek)
        assertEquals(sunday.plusDays(1), Review(of(), sunday.plusDays(2)).nextWeek)
    }

    @Test fun itCanBeDoneJustBeforeItsDay() {
        val saturday = sunday.minusDays(1)
        val id = Plan.idOf(Horizon.WEEK, monday)
        val last = Plan(Plan.idOf(Horizon.WEEK, monday.minusDays(7)), reviewed = monday.minusDays(1))
        assertEquals(listOf(false, true, true, false), listOf(3, 2, 1, 0).map { Review(of(habit("a"), last), sunday.minusDays(it)).canBeEarly })
        // With the last one still to do, that one comes first.
        assertFalse(Review(of(habit("a")), saturday).canBeEarly)
        val early = Review(of(habit("a"), last, Plan(id, early = true)), saturday)
        assertEquals(monday, early.closingWeek)
        assertTrue(early.isTimely)
        val done = of(habit("a"), last, Plan(id, early = true, reviewed = saturday))
        assertTrue(Review(done, saturday).isDone)
        assertTrue(Review(done, sunday).isDone)
        assertFalse(Review(done, sunday).isTimely)
        // On its day and two more, and then no more.
        assertEquals(listOf(true, true, true, false), (0..3).map { Review(of(habit("a")), sunday.plusDays(it)).isTimely })
    }

    @Test fun thePlanInForceIsTheOneOfTheWeekUnderWay() {
        val done = Plan(Plan.idOf(Horizon.WEEK, monday), reviewed = sunday)
        // From Wednesday on, without having done any review, nothing goes to the week before.
        assertEquals(monday, Review(of(), monday.plusDays(2)).currentWeek)
        assertEquals(monday, Review(of(), sunday).currentWeek)
        assertEquals(sunday.plusDays(1), Review(of(done), sunday).currentWeek)
        assertEquals(sunday.plusDays(1), Review(of(), sunday.plusDays(1)).currentWeek)
        assertEquals(listOf(false, true), listOf(sunday, sunday.plusDays(1)).map { Review(of(), it).isLate })
    }

    @Test fun aProjectWithoutNextActionIsStalled() {
        val project = Project("p", "p", start)
        assertEquals(listOf("p"), Review(of(project), monday).stalled.map { it.id })
        assertEquals(emptyList(), Review(of(project, Action("a", "a", start, place = "p")), monday).stalled)
        val waiting = Action("a", "a", start, place = "p", status = mapOf(start to Status.WAITING))
        assertEquals(emptyList(), Review(of(project, waiting), monday).stalled)
        val done = of(project, Action("a", "a", start, place = "p"))
            .with(listOf(Record("r", "a", RecordType.DONE, start, 1)))
        assertEquals(1, Review(done, monday).stalled.size)
        val paused = Area("area", "area", status = mapOf(start to Status.PAUSED))
        assertEquals(emptyList(), Review(of(project.copy(place = "area"), paused), monday).stalled)
    }

    @Test fun pausingAnAreaPausesWhatIsInside() {
        val now = of(
            Area("out", "out", status = mapOf(monday to Status.PAUSED)),
            Area("in", "in", parent = "out"),
            Project("p", "p", start, place = "in"),
            habit("a", place = "p"),
        )
        assertEquals(1, now.agenda.today(monday.minusDays(1)).pending.size)
        assertEquals(0, now.agenda.today(monday).pending.size)
        assertEquals(emptyList(), Review(now, monday).quietAreas)
    }

    @Test fun anAreaIsQuietWhenNothingInsideMoves() {
        val now = of(Area("out", "out"), Area("in", "in", parent = "out"), Area("empty", "empty"), habit("a", "in"))
        assertEquals(listOf("empty"), Review(now, monday).quietAreas.map { it.id })
    }

    @Test fun areasInsideEachOtherDoNotHang() {
        val now = of(Area("a", "a", parent = "b"), Area("b", "b", parent = "a"), habit("x", "a"))
        assertEquals(1, now.agenda.today(monday).pending.size)
        assertEquals(2, now.placesAbove("a").size)
    }

    @Test fun habitsBelowHalfAreShown() {
        val good = (1..28).map { Record("g$it", "good", RecordType.DONE, monday.minusDays(it), it.toLong(), monday.minusDays(it)) }
        val new = habit("new").let { a -> a.copy(routine = mapOf(monday.minusDays(13) to a.routine.values.single())) }
        val now = of(habit("good"), habit("bad"), new).with(good)
        assertEquals(listOf("bad"), Review(now, monday).struggling.map { it.action.id })
    }

    @Test fun aDayIsTooMuchOnlyWithALimit() {
        val a = habit("a", minutes = 50)
        assertFalse(Review(of(a), monday).load(monday).isTooMuch)
        val limited = of(a, Settings(minutesPerDay = mapOf(1 to 60)))
        assertFalse(Review(limited, monday).load(monday).isTooMuch)
        assertTrue(Review(limited, monday).load(monday, habit("b", minutes = 20)).isTooMuch)
        assertEquals(1, Review(limited, monday).load(monday, habit("b")).withoutEstimate)
    }

    @Test fun onlyTheFirstOfAnOrderedProjectIsNext() {
        val now = of(
            Project("p", "p", start, ordered = true),
            Action("second", "second", start, place = "p", order = 2.0),
            Action("first", "first", start, place = "p", order = 1.0),
        )
        assertEquals(listOf("first"), now.agenda.next(monday).map { it.id })
        val later = now.with(listOf(Record("r", "first", RecordType.DONE, monday, 1)))
        assertEquals(listOf("second"), later.agenda.next(monday).map { it.id })
    }
}
