// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/** What is asked about on the next day. */
class UnmarkedTest {
    /** March 2026 starts on a Sunday, so the 2nd is a Monday. */
    private fun march(day: Int) = LocalDate(2026, 3, day)
    private val start = march(2)
    private var sequence = 0L

    private fun of(vararg entities: Entity, records: List<Record> = emptyList()) =
        Snapshot().with(entities.associate { (Kinds.of(it).name to it.id) to it }).with(records)
    private fun routine(cadence: Cadence = Cadence.Every(1, Period.DAY, start), window: Period = Period.DAY, ifMissed: IfMissed = IfMissed.EXPIRES, direction: Direction = Direction.DO) =
        Action("a", "a", start, routine = mapOf(start to Routine(cadence, window, ifMissed, direction)))
    private fun record(day: Int, occasion: Int? = day, type: RecordType = RecordType.DONE, to: Int? = null, variant: String? = null) =
        Record("r${++sequence}", "a", type, march(day), sequence, occasion?.let(::march), postponedTo = to?.let(::march), variant = variant)
    /** The last days of what is asked about, from one day to another. */
    private fun Snapshot.asked(from: Int, yesterday: Int) = agenda.unmarked(march(from), march(yesterday)).map { it.last.day }

    @Test
    fun `each day that ended without a mark is asked about, the latest first`() {
        assertEquals(listOf(6, 5, 3), of(routine(), records = listOf(record(4))).asked(3, 6))
        assertEquals(emptyList(), of(routine(), records = listOf(record(4))).asked(4, 4))
        // It does not matter that a new one takes the place of what would have waited.
        assertEquals(listOf(6), of(routine(ifMissed = IfMissed.WAITS)).asked(6, 6))
    }

    @Test
    fun `what was skipped, postponed or avoided is not asked about`() {
        assertEquals(emptyList(), of(routine(), records = listOf(record(5, type = RecordType.SKIPPED))).asked(5, 5))
        val monday = routine(Cadence.Every(1, Period.WEEK, start))
        val moved = of(monday, records = listOf(record(2, type = RecordType.POSTPONED, to = 4)))
        assertEquals(listOf(emptyList(), listOf(4)), listOf(moved.asked(2, 3), moved.asked(4, 4)))
        assertEquals(march(4), moved.agenda.unmarked(march(4), march(4)).single().days.single())
        assertEquals(emptyList(), of(routine(direction = Direction.AVOID)).asked(2, 9))
    }

    @Test
    fun `a rest or a day with only the essential leaves nothing to ask`() {
        val rest = Settings(rests = mapOf(march(4) to Rest.EVERYTHING, march(6) to Rest.NONE))
        assertEquals(listOf(6, 3), of(routine(), rest).asked(3, 6))
        assertEquals(listOf(6, 5, 3), of(routine(), DayChoice("2026-03-04", minimum = true)).asked(3, 6))
        assertEquals(listOf(4), of(routine().copy(importance = Importance.ESSENTIAL), DayChoice("2026-03-04", minimum = true)).asked(4, 4))
    }

    @Test
    fun `what can be done several times a week is asked about once with the days that are free`() {
        val snapshot = of(routine(Cadence.Quota(3, Period.WEEK), Period.WEEK), records = listOf(record(3, 2), record(6, 2)))
        assertEquals(emptyList(), snapshot.asked(2, 7))
        val asked = snapshot.agenda.unmarked(march(8), march(8)).single()
        assertEquals(listOf(8, 7, 5, 4, 2), asked.days.map { it.day })
        assertEquals(2, asked.pending.doneTimes)
    }

    @Test
    fun `a task is asked about when its date goes by, unless it advanced`() {
        val task = Action("a", "a", start, due = march(5))
        assertEquals(listOf(emptyList(), listOf(5), emptyList()), listOf(of(task).asked(2, 4), of(task).asked(5, 5), of(task).asked(6, 9)))
        assertEquals(emptyList(), of(task, DayChoice("2026-03-05", advanced = mapOf("a" to true))).asked(5, 5))
        assertEquals(emptyList(), of(task, records = listOf(record(4, null))).asked(5, 5))
        assertEquals(emptyList(), of(task.copy(due = null)).asked(2, 9))
    }

    @Test
    fun `what counts from the last time is asked about once`() {
        val plants = routine(Cadence.AfterLast(3, Period.DAY, march(4)), ifMissed = IfMissed.WAITS)
        assertEquals(listOf(4), of(plants).asked(2, 9))
        assertEquals(listOf(7), of(plants, records = listOf(record(4))).asked(5, 9))
    }

    @Test
    fun `the variant is the one that was its turn`() {
        val gym = routine().copy(variants = Variants(listOf("legs", "arms"), VariantRule.InOrder))
        val asked = of(gym, records = listOf(record(3, variant = "legs"))).agenda.unmarked(march(4), march(4))
        assertEquals("arms", asked.single().pending.variant)
    }
}
