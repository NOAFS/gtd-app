// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

class DayReportTest {
    /** March 2026 starts on a Sunday, so the 2nd is a Monday. */
    private fun march(day: Int) = LocalDate(2026, 3, day)
    private val start = march(2)
    private val everything = DaySharing(withMeasures = true, withNotes = true, withReasons = true)

    private fun of(vararg entities: Entity, records: List<Record> = emptyList()) =
        Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it }).with(records)
    private fun routine(id: String, cadence: Cadence = Cadence.Every(1, Period.DAY, start), window: Period = Period.DAY, place: String? = null) =
        Action(id, id, start, place = place, routine = mapOf(start to Routine(cadence, window)))
    private fun done(id: String, day: LocalDate, occasion: LocalDate? = day, sequence: Long = 1_772_600_000_000) =
        Record("$id $day $occasion $sequence", id, RecordType.DONE, day, sequence, occasion)
    private fun Snapshot.seen(day: Int, today: Int = 20, sharing: DaySharing = everything) = reportOf(march(day), march(today), sharing)
    private fun Snapshot.result(day: Int, today: Int = 20) = seen(day, today).routines.single().result

    @Test
    fun `how a routine went`() {
        val it = of(routine("a"), records = listOf(done("a", march(3)), Record("s", "a", RecordType.SKIPPED, march(4), 1, march(4))))
        assertEquals(listOf(DayResult.MISSED, DayResult.DONE, DayResult.LEFT_OUT), (2..4).map { d -> it.result(d) })
        assertEquals(DayResult.OPEN, it.result(5, today = 5))
        assertFalse(it.seen(5, today = 5).complete)
        assertTrue(it.seen(4, today = 5).complete)
    }

    @Test
    fun `a week is open until it ends and then every day of it says the same`() {
        val it = of(routine("a", Cadence.Quota(2, Period.WEEK), Period.WEEK), records = listOf(done("a", march(3), march(2))))
        val routine = it.seen(3, today = 4).routines.single()
        assertEquals(listOf(march(2), march(8)), listOf(routine.from, routine.to))
        assertEquals(DayResult.OPEN, routine.result)
        assertEquals(2, routine.times)
        assertEquals(1, routine.marks.size)
        assertEquals(DayResult.MISSED, it.result(7))
        val both = it.with(listOf(done("a", march(6), march(2))))
        assertEquals(DayResult.DONE, both.result(2))
    }

    @Test
    fun `what is done late counts for its day and is seen on the day it was done`() {
        val it = of(routine("a", Cadence.Weekdays(setOf(DayOfWeek.MONDAY))), records = listOf(done("a", march(4), march(2))))
        assertEquals(march(4), it.seen(2).routines.single().marks.single().day)
        val late = it.seen(4).routines.single()
        assertNull(late.from)
        assertEquals(DayResult.DONE, late.result)
        assertEquals(emptyList(), it.seen(5).routines)
    }

    @Test
    fun `a rest is told with its reason only if asked`() {
        val it = of(routine("a"), Settings(rests = mapOf(march(3) to Rest.EVERYTHING, march(5) to Rest.NONE), restReasons = mapOf(march(3) to "Viaje", march(5) to "")))
        assertEquals(DayRest("everything", "Viaje"), it.seen(4).rest)
        assertEquals(DayRest("everything"), it.seen(4, sharing = DaySharing()).rest)
        assertNull(it.seen(5).rest)
        assertFalse(it.seen(4).routines.any { r -> r.result == DayResult.MISSED })
    }

    @Test
    fun `values and notes come out only if asked and private areas never`() {
        val mood = routine("Ánimo", place = "vida").copy(measures = mapOf("e" to Measure("Energía: cómo estás\n1 nada, 5 mucha", 1, 5, 1.0), "s" to Measure("Estrés", 0, 10, 2.0)))
        val it = of(
            Area("vida", "Vida"), Area("salud", "Salud"), Area("dentro", "Dentro", parent = "salud"), mood, routine("Oculta", place = "dentro"),
            Action("tarea", "Tarea", start, place = "dentro"), DayChoice(march(3).toString(), "tarea"),
            records = listOf(done("Ánimo", march(3)).copy(measures = mapOf("s" to 0.0, "e" to 4.0, "gone" to 1.0), note = "Bien")),
        )
        val all = it.seen(3, sharing = everything.copy(privateAreas = setOf("salud")))
        assertEquals(listOf(DayMeasure("Energía", 4.0, 1, 5), DayMeasure("Estrés", 0.0, 0, 10)), all.routines.single().marks.single().measures)
        assertEquals("Bien", all.routines.single().marks.single().note)
        assertEquals("Vida", all.routines.single().area)
        assertNull(all.taskOfTheDay)
        val text = it.seen(3, sharing = DaySharing(setOf("salud"))).text()
        for (word in listOf("Bien", "Energía", "Oculta", "Tarea", "Salud", "null")) assertFalse(word in text, word)
        assertTrue("\"task_of_the_day\"" in it.seen(3).text())
    }

    @Test
    fun `a number has a unit and no scale`() {
        val run = routine("Correr").copy(measures = mapOf("d" to Measure("Distancia", order = 1.0, isNumber = true, unit = "km"), "p" to Measure("Pulso", order = 2.0, isNumber = true)))
        val it = of(run, records = listOf(done("Correr", march(3)).copy(measures = mapOf("d" to 5.5, "p" to 140.0))))
        assertEquals(listOf(DayMeasure("Distancia", 5.5, unit = "km"), DayMeasure("Pulso", 140.0)), it.seen(3).routines.single().marks.single().measures)
        val text = it.seen(3).text().replace(Regex("\\s"), "")
        assertTrue("""{"name":"Distancia","value":5.5,"unit":"km"},{"name":"Pulso","value":140}""" in text, text)
    }

    @Test
    fun `the task of the day and what else was done`() {
        val it = of(
            Tag("t", "casa"), Action("a", "A", start, tags = mapOf("t" to true)), Action("b", "B", start),
            DayChoice(march(3).toString(), "b", advanced = mapOf("b" to true)), records = listOf(done("a", march(3), null)),
        )
        val day = it.seen(3)
        assertEquals(DayTask("b", "B", done = false, advanced = true), day.taskOfTheDay)
        assertEquals("a" to listOf("casa"), day.done.single().let { a -> a.id to a.tags })
        assertEquals("2026-03-04T04:53:20Z", day.done.single().mark.at)
        assertEquals(emptyList(), it.seen(4).done)
    }

    @Test
    fun `what one wants to avoid`() {
        val bad = routine("x").run { copy(routine = routine.mapValues { it.value.copy(direction = Direction.AVOID) }) }
        val it = of(bad, records = (1L..2L).map { n -> Record("$n", "x", RecordType.HAPPENED, march(3), n, null) })
        assertEquals(listOf(2, 0), listOf(3, 4).map { d -> it.seen(d).avoid.single().times })
        assertEquals(emptyList(), it.seen(3).routines)
    }

    @Test
    fun `the task offered follows the order of the person`() {
        val base = arrayOf(
            Area("casa", "Casa"), Area("jardin", "Jardín", parent = "casa"), Tag("t", "salud"),
            Action("new", "new", march(5), place = "jardin"), Action("old", "old", march(3), place = "casa"),
            Action("tagged", "tagged", march(6), tags = mapOf("t" to true)), Action("loose", "loose", start), routine("r", place = "casa"),
        )
        fun offered(vararg order: String) = of(*base, Settings(taskOrder = order.toList())).taskByOrder(march(10))?.id
        assertNull(offered())
        assertEquals("old", offered("casa", "t"))
        assertEquals("tagged", offered("t", "casa"))
        assertEquals("new", offered("jardin", "casa"))
        // With nothing left in the order, the most important of the rest, and then what is due first.
        assertEquals("loose", offered("deleted"))
        // What is never offered counts above any order, also by an area above or for what is in the list by something else.
        fun without(vararg never: String) = of(*base, Settings(taskOrder = listOf("t", "casa"), taskNever = never.toSet())).taskByOrder(march(10))?.id
        assertEquals("old", without("t", "deleted"))
        assertEquals("tagged", without("casa"))
        assertEquals("loose", without("t", "casa"))
        val rest = arrayOf(Action("later", "later", start, due = march(30)), Action("sooner", "sooner", start, due = march(20)), Action("minor", "minor", start, Importance.IMPROVEMENT, due = march(12)))
        assertEquals("sooner", of(*rest, Settings(taskOrder = listOf("casa"))).taskByOrder(march(10))?.id)
        assertEquals("minor", of(rest.last(), Settings(taskOrder = listOf("casa"))).taskByOrder(march(10))?.id)
        val done = of(*base, Settings(taskOrder = listOf("casa")), records = listOf(done("old", march(9), null)))
        assertEquals("new", done.taskByOrder(march(10))?.id)

        fun told(today: Int, sharing: DaySharing = DaySharing()) = done.reportOf(march(10), march(today), sharing).offeredTask?.id
        assertEquals("new", told(10))
        assertNull(told(11))
        assertNull(told(10, DaySharing(setOf("casa"))))
        assertNull(done.with(mapOf(("day" to "2026-03-10") to DayChoice("2026-03-10", "loose"))).reportOf(march(10), march(10), DaySharing()).offeredTask)

        // The same as in Today: what advanced before goes first, for a week.
        val worked = done.with(mapOf(("day" to "2026-03-08") to DayChoice("2026-03-08", "loose", advanced = mapOf("loose" to true))))
        fun offeredOn(day: Int, settings: Settings = worked.settings) =
            worked.with(mapOf(("settings" to Settings.ID) to settings)).reportOf(march(day), march(day), DaySharing()).offeredTask?.id
        assertEquals("loose", offeredOn(10))
        assertEquals("loose", offeredOn(15))
        assertEquals("new", offeredOn(16))
        assertEquals("new", offeredOn(10, worked.settings.copy(orderComesFirst = true)))
        assertNull(offeredOn(10, worked.settings.copy(taskOfTheDay = false)))
    }
}
