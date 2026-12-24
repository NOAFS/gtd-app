// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ICalendarTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = Instant.parse("2026-12-23T10:00:00Z")

    @Test
    fun `what is written is read the same`() {
        for (name in listOf("Llamar", "a, b; c \\ d: \"e\"", "ñ".repeat(200), "🙂".repeat(60), "\\n no es un salto", "BEGIN:VTODO")) {
            val task = VTodo("x@urdimbre", name, "uno\ndos, tres\n\nEND:VTODO", LocalDate.of(2027, 1, 3), 5, listOf("Casa, y más"), true, now)
            val text = ICalendar.write(task, now)
            assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 }, name)
            assertEquals(task.copy(categories = emptyList(), changed = now), ICalendar.read(text, zone))
        }
    }

    @Test
    fun `control characters cannot add lines`() {
        val text = ICalendar.write(VTodo("x", "a\rSTATUS:COMPLETED\u0000\u001f"), now)
        assertFalse(ICalendar.read(text, zone)!!.isDone)
        assertEquals("aSTATUS:COMPLETED", ICalendar.read(text, zone)!!.name)
    }

    @Test
    fun `reads what other apps write`() {
        val task = ICalendar.read(
            """
            BEGIN:VCALENDAR
            BEGIN:VTIMEZONE
            TZID:Europe/Madrid
            END:VTIMEZONE
            BEGIN:VTODO
            UID:abc
            BEGIN:VALARM
            SUMMARY:Alarma
            DESCRIPTION:De la alarma
            END:VALARM
            SUMMARY;LANGUAGE=es;X="a:b":Comprar\, y
              guardar
            DUE;TZID=Europe/Madrid:20270103T003000
            COMPLETED:20261231T233000Z
            STATUS:COMPLETED
            END:VTODO
            END:VCALENDAR
            """.trimIndent(),
            zone,
        )!!
        assertEquals("Comprar, y guardar", task.name)
        assertEquals("", task.note)
        assertEquals(LocalDate.of(2027, 1, 3), task.due)
        assertTrue(task.isDone)
    }

    @Test
    fun `nonsense is not a task`() {
        for (text in listOf("", "hola", "BEGIN:VTODO\nSUMMARY:sin nombre\nEND:VTODO", "END:VTODO\nEND:VTODO", "BEGIN:VEVENT\nUID:1\nEND:VEVENT")) {
            assertNull(ICalendar.read(text, zone), text)
        }
        assertNull(ICalendar.read("BEGIN:VTODO\nUID:1\nDUE:20279999\nEND:VTODO", zone)!!.due)
    }
}
