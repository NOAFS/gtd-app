// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

/** What is remembered to go faster must never show anything old. */
class RememberedTest {
    private val day = LocalDate(2026, 3, 2)
    private val area = Area("area", "Home")
    private val action = Action("a", "Water the plants", day, routine = mapOf(day to Routine(Cadence.Every(1, Period.DAY, day))), place = "area")

    private fun Snapshot.withEntities(vararg entities: Entity) = with(entities.associateBy { Kinds.of(it).name to it.id })

    @Test
    fun aRecordChangesTodayAndTheActionsStayAsTheyWere() {
        val before = Snapshot().withEntities(area, action)
        assertEquals(1, before.agenda.today(day).pending.size)
        val done = before.with(listOf(Record("r", "a", RecordType.DONE, day, 1, day)))
        assertSame(before.actionsInPlace, done.actionsInPlace)
        assertEquals(0, done.agenda.today(day).pending.size)
        assertEquals(1, before.agenda.today(day).pending.size)
        assertEquals(1, done.agenda.today(day.plusDays(1)).pending.size)
        val undone = done.with(listOf(Record("u", "a", RecordType.UNDONE, day, 2, cancels = setOf("r"))))
        assertEquals(1, undone.agenda.today(day).pending.size)
        assertEquals(emptyMap(), undone.records.doneDays("a"))
    }

    @Test
    fun pausingAPlaceStillPausesWhatIsInIt() {
        val before = Snapshot().withEntities(area, action).with(listOf(Record("r", "a", RecordType.SKIPPED, day.minusDays(1), 1)))
        assertEquals(1, before.agenda.today(day).pending.size)
        val paused = before.withEntities(area.copy(status = mapOf(day to Status.PAUSED)))
        assertEquals(0, paused.agenda.today(day).pending.size)
    }

    @Test
    fun datesAreReadAsBefore() {
        for (text in listOf("2026-03-02", "2024-02-29", "0001-01-01", "9999-12-31", "+12026-03-02", "-0044-03-15")) {
            assertEquals(LocalDate.parse(text), Json.decodeFromString(DaySerializer, "\"$text\""))
            assertEquals("\"$text\"", Json.encodeToString(DaySerializer, LocalDate.parse(text)))
        }
        for (text in listOf("2026-02-29", "2026-13-01", "2026-3-2", "2026/03/02", "", "2026-03-0२", "2026-03-02T10:00")) {
            assertFailsWith<IllegalArgumentException>(text) { Json.decodeFromString(DaySerializer, "\"$text\"") }
        }
    }
}
