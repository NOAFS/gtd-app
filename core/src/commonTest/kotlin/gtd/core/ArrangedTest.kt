// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** What the screens show and in which order, without opening them. */
class ArrangedTest {
    private val start = LocalDate(2026, 1, 1)
    private val monday = LocalDate(2026, 3, 2)

    private fun of(vararg entities: Entity) = Snapshot().with(entities.associateBy { Kinds.of(it).name to it.id })

    private fun daily(id: String, minutes: Int? = null, order: Double = 0.0, place: String? = null) = Action(
        id, id, start, minutes = minutes, order = order, place = place,
        routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start), ifMissed = IfMissed.EXPIRES)),
    )

    private fun List<Nested>.shown() = map { it.place.id to it.depth }

    @Test fun eachAreaHoldsWhatIsInIt() {
        val data = of(
            Area("home", "Home", order = 2.0), Area("health", "Health", order = 1.0), Area("garden", "Garden", parent = "home"),
            Project("bath", "Bath", start, "home"), Goal("run", "Run", start, "health"), Project("trip", "Trip", start),
        )
        assertEquals(listOf("health" to 0, "run" to 1, "home" to 0, "bath" to 1, "garden" to 1, "trip" to 0), data.tree().shown())
        assertEquals(listOf("health" to 0, "home" to 0, "garden" to 1), data.tree(withProjects = false).shown())
        val withoutGoals = data.with(mapOf((Kinds.SETTINGS.name to Settings.ID) to Settings(goals = false)))
        assertFalse(withoutGoals.tree().any { it.place.id == "run" })
    }

    @Test fun nothingIsHiddenWhenItsAreaIsLost() {
        val lost = of(Area("a", "a", parent = "gone"), Project("p", "p", start, "gone"))
        assertEquals(listOf("a" to 0, "p" to 0), lost.tree().shown())
        val inEachOther = of(Area("a", "a", parent = "b"), Area("b", "b", parent = "a"))
        assertEquals(setOf("a", "b"), inEachOther.tree().map { it.place.id }.toSet())
        assertEquals(2, inEachOther.tree().size)
    }

    @Test fun whatCanBeMovedIsWhatIsLeftToDo() {
        val data = of(
            Area("home", "Home"), daily("habit", place = "home"), Action("b", "b", start, place = "home", order = 2.0),
            Action("a", "a", start, place = "home", order = 1.0), Action("done", "done", start, place = "home"),
            Action("lost", "lost", start, place = "gone"), Action("loose", "loose", start),
        ).with(listOf(Record("r", "done", RecordType.DONE, start, 1)))
        assertEquals(listOf("a", "b", "habit"), data.movableFrom("home").map { it.id })
        assertEquals(setOf("lost", "loose"), data.movableFrom(null).map { it.id }.toSet())
        assertEquals(2, data.countLoose())
    }

    @Test fun movingChangesOnlyWhatMoves() {
        val orders = listOf(1.0, 2.0, 3.0, 4.0)
        assertEquals(mapOf(2 to 1.5), ordersToMove(orders, 2, 1))
        assertEquals(mapOf(3 to 0.0), ordersToMove(orders, 3, 0))
        assertEquals(mapOf(0 to 3.5), ordersToMove(orders, 0, 2))
        assertEquals(mapOf(1 to 5.0), ordersToMove(orders, 1, 3))
        for ((from, to) in listOf(1 to 1, 0 to -1, 3 to 4, -1 to 0)) assertTrue(ordersToMove(orders, from, to).isEmpty())
    }

    @Test fun movingBetweenTwoWithTheSameOrderAlsoWorks() {
        val orders = listOf(1.0, 1.0, 1.0, 9.0)
        for (from in orders.indices) for (to in orders.indices) {
            val new = ordersToMove(orders, from, to)
            val wanted = orders.indices.toMutableList().apply { add(to, removeAt(from)) }
            assertEquals(wanted, orders.indices.sortedBy { new[it] ?: orders[it] }, "$from to $to")
        }
    }

    @Test fun somethingMovesAmongWhatIsOnItsList() {
        val data = of(
            Action("a", "a", start, order = 1.0), Action("b", "b", start, order = 2.0), Action("c", "c", start, order = 3.0),
            daily("habit", order = 0.0), Area("one", "one", order = 1.0), Area("two", "two", order = 2.0), Area("in", "in", parent = "one"),
            Project("p", "p", start, place = "gone", order = 2.0), Project("q", "q", start, order = 1.0),
        )
        fun around(one: Entity) = data.listWith(one).map { it.id }
        assertEquals(listOf("a", "b", "c"), around(data.actions.getValue("b")))
        assertEquals(listOf("habit"), around(data.actions.getValue("habit")))
        assertEquals(listOf("one", "two"), around(data.areas.getValue("two")))
        assertEquals(listOf("q", "p"), around(data.projects.getValue("p")))
        assertTrue(around(Tag("t", "t")).isEmpty())
        assertEquals(listOf<Entity>(data.areas.getValue("two").copy(order = 0.0)), moved(data.areasIn(null), 1, 0))
    }

    @Test fun searchingFindsWithoutAccentsAndTheNameComesFirst() {
        val data = of(
            Action("note", "Llamar", start, note = "Preguntar por la música"), Action("name", "Música nueva", start),
            Project("p", "Fiesta", start, note = "musica y comida"), Tag("t", "música"), Capture("c", "Otra cosa", start),
        )
        val found = data.search("MUSICA").map { it.id }
        assertEquals("name", found.first())
        assertEquals(setOf("name", "note", "p"), found.toSet())
        assertEquals(listOf("p"), data.search("comida  fiesta").map { it.id })
        assertTrue(data.search("  ").isEmpty() && data.search("nada").isEmpty())
    }

    @Test fun whatIsAlreadyThereIsRecognised() {
        val data = of(
            Capture("note", "Comprar un filtro para la cafetera", start), Action("milk", "Comprar leche", start), Action("bread", "Pedir pan", start),
            Action("plants", "Regar las plantas", start), Project("trip", "Viaje a Oporto", start), Area("area", "Viaje"),
        )
        fun like(text: String) = data.similar(text).map { it.id }
        assertEquals(listOf("note"), like("filtros de cafetera"))
        assertEquals(listOf("bread"), like("Comprar pan"), "sharing only the verb is not enough")
        assertEquals(listOf("plants"), like("regar planta"))
        assertEquals(listOf("trip"), like("Organizar viaje"))
        assertEquals(setOf("note", "milk"), like("Comprar").toSet())
        for (nothing in listOf("", "  ", "la", "para las", "Llamar")) assertTrue(like(nothing).isEmpty(), nothing)
    }

    @Test fun whatIsDoneOrPausedIsTold() {
        val paused = mapOf(start to Status.PAUSED)
        val data = of(
            Action("old", "Pintar la valla", start), Action("new", "Pintar la valla", start), Area("a", "a", status = paused),
            Project("p", "p", start, place = "a"), Action("in", "in", start, place = "p"), Capture("c", "c", start),
        ).with(listOf(Record("r", "old", RecordType.DONE, start, 1)))
        assertEquals(listOf("new", "old"), data.search("valla").map { it.id })
        assertEquals(listOf("new", "old"), data.similar("pintar valla").map { it.id })
        assertEquals(listOf(true, false), listOf("old", "new").map { data.isOver(data.actions.getValue(it)) })
        val seen = listOf(data.actions.getValue("new"), data.projects.getValue("p"), data.actions.getValue("in"), data.captures.getValue("c"))
        assertEquals(listOf(Status.ACTIVE, Status.PAUSED, Status.PAUSED, null), seen.map { data.statusOf(it, monday) })
    }

    @Test fun nextFiltersByTimeTagsAndPlace() {
        val data = of(Area("home", "Home"), Project("bath", "Bath", start, "home"))
        val action = Action("a", "a", start, place = "bath", minutes = 15, tags = mapOf("phone" to true, "old" to false))
        fun fits(filter: NextFilter) = data.fits(action, filter)
        assertTrue(fits(NextFilter()))
        assertEquals(listOf(false, true), listOf(5, 15).map { fits(NextFilter(minutes = it)) })
        assertFalse(data.fits(action.copy(minutes = null), NextFilter(minutes = 60)))
        assertTrue(fits(NextFilter(shown = setOf("phone", "other"))))
        assertFalse(fits(NextFilter(shown = setOf("old"))))
        assertFalse(fits(NextFilter(hidden = setOf("phone"))))
        assertTrue(fits(NextFilter(hidden = setOf("old"))))
        assertEquals(listOf(true, true, false), listOf("bath", "home", "work").map { fits(NextFilter(place = it)) })
    }

    @Test fun onlyTheDaysMadeWorseAreSaid() {
        val data = of(Settings(minutesPerDay = mapOf(1 to 30, 2 to 60)), daily("there", minutes = 25))
        val review = Review(data, monday)
        assertEquals(listOf(monday), review.overloadedBy(daily("new", minutes = 10)).map { it.day })
        assertTrue(review.overloadedBy(daily("new")).isEmpty())
        val once = Action("once", "once", start, due = monday.plusDays(1), minutes = 40)
        assertEquals(listOf(65), review.overloadedBy(once).map { it.minutes })
        assertTrue(review.overloadedBy(once.copy(due = monday.minusDays(6))).isEmpty())
        assertTrue(review.overloadedBy(data.actions.getValue("there"), isNew = false).isEmpty())
    }

    @Test fun theCandidatesLeftAreThoseStillToDo() {
        val data = of(
            Action("later", "later", start, Importance.IMPROVEMENT), Action("first", "first", start, Importance.ESSENTIAL),
            Action("done", "done", start), daily("habit"),
        ).with(listOf(Record("r", "done", RecordType.DONE, start, 1)))
        val plan = Plan("p", candidates = listOf("later", "first", "done", "habit", "gone").associateWith { true })
        assertEquals(listOf("first", "later"), data.candidates(plan).map { it.id })
    }
}
