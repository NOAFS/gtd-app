// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** What a rest pauses, and what is done all the same. */
class RestTest {
    /** March 2026 starts on a Sunday, so the 2nd is a Monday. */
    private fun march(day: Int) = LocalDate(2026, 3, day)
    private val start = march(2)

    private fun of(vararg entities: Entity) = Snapshot().with(entities.associateBy { Kinds.of(it).name to it.id })
    private fun routine(id: String, cadence: Cadence = Cadence.Every(1, Period.DAY, start), importance: Importance = Importance.IMPORTANT, place: String? = null, tag: String? = null) =
        Action(id, id, start, place = place, importance = importance, tags = listOfNotNull(tag).associateWith { true }, routine = mapOf(start to Routine(cadence)))
    private fun done(id: String, day: Int, occasion: LocalDate? = march(day)) = Record("$id $day", id, RecordType.DONE, march(day), day.toLong(), occasion)
    private fun rest(rest: Rest, vararg also: String) =
        Settings(rests = mapOf(march(10) to rest, march(15) to Rest.NONE), restPauses = mapOf(march(10) to also.toSet(), march(15) to emptySet()))

    private fun Snapshot.pending(day: Int) = agenda.today(march(day)).pending.map { it.action.id }.sorted()
    private fun Snapshot.paused(day: Int) = agenda.today(march(day)).paused.map { it.action.id }.sorted()
    private fun Snapshot.went(id: String, today: Int = 20) = agenda.consistency(actionsInPlace.first { it.id == id }, start, march(today), march(today))

    private val things = arrayOf<Entity>(
        Area("work", "Work"), Area("office", "Office", parent = "work"), Tag("home", "home"),
        routine("exercise", importance = Importance.ESSENTIAL, tag = "home"), routine("teeth", importance = Importance.ESSENTIAL),
        routine("mail", place = "office"), routine("read"),
    )

    @Test
    fun `areas and tags are paused besides what the rest says`() {
        val essential = of(*things, rest(Rest.ONLY_ESSENTIAL, "home"))
        assertEquals(listOf("teeth"), essential.pending(10))
        assertEquals(listOf("exercise", "mail", "read"), essential.paused(10))
        val chosen = of(*things, rest(Rest.CHOSEN, "work"))
        assertEquals(listOf("exercise", "read", "teeth") to listOf("mail"), chosen.pending(14) to chosen.paused(14))
        for (day in listOf(9, 15)) assertEquals(4 to 0, chosen.pending(day).size to chosen.paused(day).size)
        assertEquals(4, of(*things, rest(Rest.EVERYTHING)).paused(12).size)
    }

    @Test
    fun `what was chosen pauses nothing once the rest is over`() {
        // An older version ends a rest without knowing what else was paused.
        val ended = of(*things, Settings(rests = mapOf(march(10) to Rest.CHOSEN, march(12) to Rest.NONE), restPauses = mapOf(march(10) to setOf("home"))))
        assertEquals(listOf("exercise"), ended.paused(11))
        assertEquals(emptyList(), ended.paused(12))
    }

    @Test
    fun `what the person paused by hand is not offered`() {
        val it = of(routine("a").copy(status = mapOf(start to Status.PAUSED)), Area("off", "off", status = mapOf(start to Status.PAUSED)), routine("b", place = "off"), rest(Rest.EVERYTHING))
        assertEquals(emptyList(), it.paused(11))
    }

    @Test
    fun `what is done while resting counts and what is not done does not`() {
        val before = of(routine("a"), rest(Rest.EVERYTHING))
        assertEquals(Consistency(0, 13, 0), before.went("a"))
        val after = before.with(listOf(done("a", 11)))
        assertEquals(Consistency(1, 13, 0), after.went("a"))
        assertEquals(emptyList(), after.paused(11))
        assertEquals(listOf("a"), after.agenda.today(march(11)).done.map { it.action.id })
        assertEquals(listOf("a"), after.paused(12))
        val undone = after.with(listOf(Record("u", "a", RecordType.UNDONE, march(11), 99, cancels = setOf("a 11"))))
        assertEquals(before.went("a"), undone.went("a"))
    }

    @Test
    fun `a part of a week paused from start to end is not a miss`() {
        val week = routine("a", Cadence.Quota(2, Period.WEEK))
        val settings = Settings(rests = mapOf(march(9) to Rest.EVERYTHING, march(16) to Rest.NONE))
        val once = of(week, settings).with(listOf(done("a", 10, march(9))))
        assertEquals(Consistency(0, 1, 1), once.went("a", today = 16))
        assertEquals(1, once.agenda.today(march(12)).paused.single().doneTimes)
        assertEquals(Consistency(1, 1, 0), once.with(listOf(done("a", 12, march(9)))).went("a", today = 16))
    }

    @Test
    fun `doing something late while resting takes nothing away`() {
        val rule = Routine(Cadence.Weekdays(setOf(march(11).dayOfWeek)), ifMissed = IfMissed.WAITS)
        val action = routine("a").copy(created = march(10), routine = mapOf(march(10) to rule), gains = mapOf(march(10) to Gain(coins = 5, penalty = true)))
        val it = of(action, rest(Rest.EVERYTHING).copy(penalties = true)).with(listOf(done("a", 13, march(11))))
        assertEquals(5, Rewards(it, march(16)).balance)
    }

    @Test
    fun `one-off actions can be done too and nothing presses`() {
        val it = of(Action("bill", "bill", start, due = march(9)), Action("shelf", "shelf", start), rest(Rest.EVERYTHING))
        assertEquals(listOf("bill") to false, it.paused(11) to it.agenda.today(march(11)).paused.single().isPressing)
        assertEquals(emptyList<Action>() to listOf("shelf"), it.agenda.next(march(11)) to it.agenda.nextPaused(march(11)).map { a -> a.id })
        assertEquals(listOf("shelf") to emptyList<Action>(), it.agenda.next(march(15)).map { a -> a.id } to it.agenda.nextPaused(march(15)))
    }

    @Test
    fun `the task of the day can be something that is paused`() {
        val it = of(
            Action("bill", "bill", start, due = march(9)), Action("shelf", "shelf", start), Action("roof", "roof", start), Area("house", "house"),
            Action("door", "door", start, place = "house"), rest(Rest.EVERYTHING).copy(taskOrder = listOf("house")),
            DayChoice("${march(11)}", task = "shelf"), DayChoice("${march(12)}", task = "bill"),
        )
        assertEquals(listOf("shelf") to listOf("bill"), it.pending(11) to it.paused(11))
        assertEquals(setOf("roof", "door"), it.agenda.nextPaused(march(11)).mapTo(HashSet()) { a -> a.id })
        assertEquals(listOf("bill") to emptyList(), it.pending(12) to it.paused(12))
        assertEquals(false, it.agenda.today(march(12)).pending.single().late)
        assertEquals("shelf", it.reportOf(march(11), march(11), DaySharing()).taskOfTheDay?.name)
        // Nothing is offered while everything rests.
        assertEquals(emptyList<String>() to null, it.pending(13) to it.reportOf(march(13), march(13), DaySharing()).offeredTask)
    }

    @Test
    fun `what is paused is not recalled`() {
        val timed = routine("a", tag = "home").copy(time = LocalTime(9, 0))
        val it = of(timed, rest(Rest.CHOSEN, "home"))
        assertEquals(LocalDateTime(march(15), LocalTime(9, 0)), it.agenda.nextReminder(LocalDateTime(march(9), LocalTime(10, 0)), 4))
    }

    private val minimum = DayChoice("${march(10)}", minimum = true)

    @Test
    fun `a minimum day pauses all but the essential as a rest of one day does`() {
        val bill = Action("bill", "bill", start, due = march(10), visibleFrom = march(9), time = LocalTime(18, 0))
        val some = arrayOf<Entity>(*things, bill, Action("shelf", "shelf", start), Action("tax", "tax", start, importance = Importance.ESSENTIAL))
        val rest = of(*some, Settings(rests = mapOf(march(10) to Rest.ONLY_ESSENTIAL, march(11) to Rest.NONE)))
        val day = of(*some, minimum)
        for (it in listOf(rest, day)) {
            assertEquals(listOf("exercise", "teeth") to listOf("bill", "mail", "read"), it.pending(10) to it.paused(10))
            assertEquals(listOf("tax") to listOf("shelf"), it.agenda.next(march(10)).map { a -> a.id } to it.agenda.nextPaused(march(10)).map { a -> a.id })
            assertEquals(emptyList(), it.agenda.reminders(LocalDateTime(march(10), LocalTime(17, 0)), LocalDateTime(march(10), LocalTime(19, 0)), 4))
            assertEquals(emptyList(), it.paused(11))
            assertEquals(listOf("shelf", "tax"), it.agenda.next(march(11)).map { a -> a.id }.sorted())
        }
        val done = day.with(listOf(done("read", 10)))
        assertEquals(listOf("read") to listOf("bill", "mail"), done.agenda.today(march(10)).done.map { it.action.id } to done.paused(10))
    }

    @Test
    fun `a minimum day takes nothing away and what waits comes back`() {
        val gain = mapOf(start to Gain(coins = 5, penalty = true))
        val on = Settings(penalties = true)
        val bill = Action("bill", "bill", start, due = march(10), gains = gain)
        assertEquals(0, Rewards(of(bill, on, minimum), march(12)).balance)
        assertEquals(-5, Rewards(of(bill.copy(importance = Importance.ESSENTIAL), on, minimum), march(12)).balance)
        val tuesdays = routine("a", Cadence.Weekdays(setOf(march(10).dayOfWeek))).copy(created = march(9), gains = mapOf(march(9) to gain.getValue(start)))
        val it = of(tuesdays, on, minimum)
        assertEquals(listOf("a") to listOf("a"), it.paused(10) to it.pending(11))
        assertEquals(5, Rewards(it.with(listOf(done("a", 11, march(10)))), march(12)).balance)
    }

    @Test
    fun `a week with a minimum day is not a miss`() {
        val week = routine("a", Cadence.Quota(3, Period.WEEK)).copy(created = march(9), routine = mapOf(march(9) to Routine(Cadence.Quota(3, Period.WEEK))))
        assertEquals(Consistency(0, 1, 0), of(week).went("a", today = 16))
        assertEquals(Consistency(0, 0, 1), of(week, minimum).went("a", today = 16))
    }

    @Test
    fun `other programs know what was chosen and what was done`() {
        val it = of(*things, rest(Rest.CHOSEN, "home", "work", "gone")).with(listOf(done("mail", 11)))
        val report = it.reportOf(march(11), march(20), DaySharing())
        assertEquals(DayRest("chosen", null, listOf("Work", "home")), report.rest)
        val mail = report.routines.single { r -> r.name == "mail" }
        assertEquals(listOf(march(11), march(11), DayResult.DONE), listOf(mail.from, mail.to, mail.result))
        assertTrue(report.routines.none { r -> r.name == "exercise" })
        assertEquals(listOf("home"), it.reportOf(march(11), march(20), DaySharing(privateAreas = setOf("work"))).rest?.alsoPaused)
    }

    @Test
    fun `a way of resting that this version does not know is left out alone`() {
        val fields = Kinds.SETTINGS.fields.of(rest(Rest.EVERYTHING).copy(changeHour = 6)) + ("rests/${march(10)}" to JsonPrimitive("FROM_THE_FUTURE"))
        val read = Kinds.SETTINGS.fields.entity(Settings.ID, fields)
        assertEquals(6, read.changeHour)
        assertNull(read.rests[march(10)])
        assertEquals(Rest.NONE, read.rests[march(15)])
        assertTrue(fields.getValue("restPauses/${march(10)}") is JsonArray)
    }

    @Test
    fun `what was chosen for a reason comes back whatever its name`() {
        val settings = Settings(restChoices = mapOf("Boda / viaje" to RestChoice(Rest.CHOSEN, setOf("home"))))
        assertEquals(settings, Kinds.SETTINGS.fields.entity(Settings.ID, Kinds.SETTINGS.fields.of(settings)))
    }
}
