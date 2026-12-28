// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

class GameDaysTest {
    /** March 2026 starts on a Sunday, so the 2nd is a Monday. */
    private fun march(day: Int) = LocalDate(2026, 3, day)
    private val start = march(2)

    private fun of(vararg entities: Entity, records: List<Record> = emptyList()) =
        Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it }).with(records)
    private fun routine(cadence: Cadence = Cadence.Every(1, Period.DAY, start), window: Period = Period.DAY, direction: Direction = Direction.DO, level: Importance = Importance.ESSENTIAL) =
        Action("a", "a", start, level, routine = mapOf(start to Routine(cadence, window, direction = direction)))
    private fun task(due: LocalDate? = null) = Action("a", "a", start, Importance.ESSENTIAL, due = due)
    private var sequence = 0L
    private fun record(day: LocalDate, occasion: LocalDate? = day, type: RecordType = RecordType.DONE, to: LocalDate? = null) =
        Record("r${++sequence}", "a", type, day, sequence, occasion, postponedTo = to)

    /** Done and planned on those [days] of March, of the essential things. */
    private fun Snapshot.counts(days: IntRange, today: Int) = gameDays(march(today)).associateBy { it.day }
        .let { all -> days.map { d -> all.getValue(march(d)).counts.getValue("essential").run { "$done/$planned" } } }

    @Test
    fun `each day counts what was done and what was not`() {
        val it = of(routine(), records = listOf(record(march(2)), record(march(4)), record(march(5), type = RecordType.SKIPPED)))
        assertEquals(listOf("1/1", "0/1", "1/1", "0/0", "0/1"), it.counts(2..6, today = 6))
    }

    @Test
    fun `there are as many days as asked for and today is the last and not complete`() {
        val days = of(routine()).gameDays(march(31), 30)
        assertEquals(30, days.size)
        assertEquals(march(2) to march(31), days.first().day to days.last().day)
        assertTrue(days.dropLast(1).all { it.complete })
        assertFalse(days.last().complete)
        assertEquals(1, of(routine()).gameDays(march(31), 1).size)
    }

    @Test
    fun `what takes a week counts once for each time and never on every day`() {
        val quota = routine(Cadence.Quota(3, Period.WEEK), Period.WEEK)
        val marks = listOf(record(march(3), march(2)), record(march(5), march(2)))
        // Until Sunday there is time.
        assertEquals(listOf("0/0", "1/1", "0/0", "1/1", "0/0", "0/0"), of(quota, records = marks).counts(2..7, today = 7))
        assertEquals("0/1", of(quota, records = marks).counts(8..8, today = 8).single())
        assertEquals("0/1", of(quota, records = marks).counts(8..8, today = 20).single())
        val anyDay = routine(Cadence.Weekdays(setOf(DayOfWeek.MONDAY)), Period.WEEK)
        assertEquals(listOf("0/0", "0/0", "0/0", "0/0", "0/0", "0/0", "0/1"), of(anyDay).counts(2..8, today = 9))
    }

    @Test
    fun `what is done late moves to the day it was done and is not counted twice`() {
        val monday = routine(Cadence.Weekdays(setOf(DayOfWeek.MONDAY)))
        assertEquals(listOf("0/1", "0/0", "0/0"), of(monday).counts(2..4, today = 4))
        assertEquals(listOf("0/0", "0/0", "1/1"), of(monday, records = listOf(record(march(4), march(2)))).counts(2..4, today = 4))
        assertEquals(listOf("0/1", "0/0", "0/0"), of(task(due = march(2))).counts(2..4, today = 4))
        assertEquals(listOf("0/0", "0/0", "1/1"), of(task(due = march(2)), records = listOf(record(march(4), null))).counts(2..4, today = 4))
    }

    @Test
    fun `tasks without a date count only when done and what is ahead not yet`() {
        assertEquals(listOf("0/0", "0/0"), of(task()).counts(2..3, today = 3))
        assertEquals(listOf("0/0", "1/1"), of(task(), records = listOf(record(march(3), null), record(march(4), null))).counts(2..3, today = 4))
        assertEquals(listOf("0/0", "0/0"), of(task(due = march(9))).counts(2..3, today = 3))
    }

    @Test
    fun `what is postponed counts on the new day`() {
        assertEquals(listOf("0/0", "0/0", "0/1"), of(task(due = march(2)), records = listOf(record(march(2), null, RecordType.POSTPONED, march(4)))).counts(2..4, today = 5))
        val monday = routine(Cadence.Weekdays(setOf(DayOfWeek.MONDAY)))
        val away = of(monday, records = listOf(record(march(2), march(2), RecordType.POSTPONED, march(4))))
        assertEquals(listOf("0/0", "0/0"), away.counts(2..3, today = 3))
        assertEquals(listOf("0/0", "0/0", "0/1"), away.counts(2..4, today = 5))
    }

    @Test
    fun `what is counted from the last time is asked for once`() {
        val it = of(routine(Cadence.AfterLast(3, Period.DAY, march(3))), records = listOf(record(march(4), march(3))))
        assertEquals(listOf("0/0", "0/0", "1/1", "0/0", "0/0"), it.counts(2..6, today = 6))
        assertEquals(listOf("0/1", "0/0"), it.counts(7..8, today = 8))
    }

    @Test
    fun `resting is told and what it pauses is not asked for but can be done`() {
        val rest = Settings(rests = mapOf(march(3) to Rest.EVERYTHING, march(6) to Rest.NONE), restReasons = mapOf(march(3) to "Viaje"))
        val it = of(routine(), rest, records = listOf(record(march(4))))
        assertEquals(listOf("0/1", "0/0", "1/1", "0/0", "0/1"), it.counts(2..6, today = 6))
        assertEquals(listOf(false, true, true, true, false), it.gameDays(march(6), 5).map { d -> d.resting })
    }

    @Test
    fun `on a day of only the essential the rest is not missed`() {
        val it = of(routine(level = Importance.IMPROVEMENT), DayChoice(march(3).toString(), minimum = true))
        assertEquals(listOf(1, 0, 1), it.gameDays(march(4), 3).map { d -> d.counts.getValue("improvement").planned })
    }

    @Test
    fun `what is to be avoided or waits for others does not count`() {
        assertEquals(listOf("0/0", "0/0"), of(routine(direction = Direction.AVOID), records = listOf(record(march(2), null, RecordType.HAPPENED))).counts(2..3, today = 3))
        assertEquals("0/0", of(task(due = march(2)).copy(status = mapOf(march(2) to Status.WAITING))).counts(2..2, today = 3).single())
    }

    @Test
    fun `undoing and marking twice`() {
        val mark = record(march(3))
        val both = of(routine(), records = listOf(mark, record(march(3))))
        assertEquals("1/1", both.counts(3..3, today = 3).single())
        val one = of(routine(), records = listOf(mark))
        assertEquals("0/1", one.with(listOf(Record("u", "a", RecordType.UNDONE, march(4), 99, cancels = setOf(mark.id)))).counts(3..3, today = 4).single())
    }

    @Test
    fun `nothing of what the person wrote goes out`() {
        val secret = "Secreto"
        val it = of(
            Action("a", secret, start, note = secret, tags = membersOf("t"), measures = mapOf("m" to Measure(secret, 1, 5)), place = "p", routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start)))),
            Tag("t", secret), Area("p", secret), Settings(rests = mapOf(march(3) to Rest.EVERYTHING), restReasons = mapOf(march(3) to secret)),
            records = listOf(record(march(3)).copy(note = secret, measures = mapOf("m" to 4.0))),
        )
        val text = GameDays(today = march(4), levels = listOf(GameLevel("essential", "Esencial")), days = it.gameDays(march(4), 2)).text()
        assertEquals(
            """{"format":"urdimbre game days 1","today":"2026-03-04","levels":[{"id":"essential","name":"Esencial"}],"days":[""" +
                """{"day":"2026-03-03","complete":true,"resting":true,"updated":"","counts":{"essential":{"planned":0,"done":0},"important":{"planned":1,"done":1},"improvement":{"planned":0,"done":0}}},""" +
                """{"day":"2026-03-04","complete":false,"resting":true,"updated":"","counts":{"essential":{"planned":0,"done":0},"important":{"planned":0,"done":0},"improvement":{"planned":0,"done":0}}}]}""",
            text,
        )
    }

    @Test
    fun `only the chosen tags go out and each one counts by itself`() {
        val it = of(
            Tag("t1", "Leer"), Tag("t2", "Calma"), Tag("t3", "Secreta"),
            Action("a", "a", start, Importance.ESSENTIAL, tags = membersOf("t1", "t2", "t3"), routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start)))),
            Action("b", "b", start, tags = mapOf("t1" to true, "t2" to false), due = march(3)),
            records = listOf(record(march(3))),
        )
        val without = it.forGame(march(3), emptySet()) { "n" }
        assertFalse("tag" in without.text(), "It is as it was before there were tags")
        val some = it.forGame(march(3), setOf("t1", "t2", "gone")) { "n" }
        assertEquals(listOf(GameTag("t1", "Leer"), GameTag("t2", "Calma")), some.tags)
        assertEquals(mapOf("t1" to GameCount(1, 0), "t2" to GameCount(1, 0)), some.days.single { d -> d.day == march(2) }.tagCounts)
        // What has two is in both, and what no longer has one is not there.
        assertEquals(mapOf("t1" to GameCount(2, 1), "t2" to GameCount(1, 1)), some.days.last().tagCounts)
        // Every day has them all, also with nothing.
        assertTrue(some.days.all { d -> d.tagCounts.keys == setOf("t1", "t2") })
        assertFalse("t3" in some.text() || "Secreta" in some.text())
        assertEquals(without.days.map { d -> d.counts }, some.days.map { d -> d.counts })
        assertTrue(""""tags":[{"id":"t1","name":"Leer"},{"id":"t2","name":"Calma"}],"days":""" in some.text())
        assertTrue(""""tagCounts":{"t1":{"planned":2,"done":1},"t2":{"planned":1,"done":1}}}]}""" in some.text())
    }

    @Test
    fun `the state of the game is read without trusting it`() {
        val state = GameState.read("""{"format":"urdimbre game state 1","hero":{"name":"Ana\nB","level":3,"progress":7,"gold":1},"village":{"name":"${"x".repeat(500)}","buildings":-1},"new":[]}""")
        assertEquals(GameHero("Ana B", 3, null), state.hero)
        assertEquals(60, state.village!!.name!!.length)
        assertEquals(null, state.village.buildings)
        assertEquals(GameState(), GameState.read("""{"format":"urdimbre game state 1"}"""))
        for (bad in listOf("", "[]", "{}", """{"format":"urdimbre game state 2"}""", """{"format":"urdimbre game state 1","hero":4}""")) assertFailsWith<IllegalArgumentException>(bad) { GameState.read(bad) }
    }
}
