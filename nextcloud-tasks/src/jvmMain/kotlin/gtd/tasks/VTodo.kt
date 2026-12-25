// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A task as the other apps see it. */
internal data class VTodo(
    val uid: String,
    val name: String,
    val note: String = "",
    val due: LocalDate? = null,
    /** 1 is the highest and 9 the lowest; 0 is none. */
    val priority: Int = 0,
    val categories: List<String> = emptyList(),
    val isDone: Boolean = false,
    val completed: Instant? = null,
    val changed: Instant? = null,
    val repeats: Boolean = false,
)

/** Writes and reads the iCalendar format, RFC 5545, only for tasks. */
internal object ICalendar {
    fun write(task: VTodo, now: Instant): String {
        val lines = buildList {
            add("BEGIN:VCALENDAR")
            add("VERSION:2.0")
            add("PRODID:-//urdimbre//tasks//EN")
            add("BEGIN:VTODO")
            add("UID:${escape(task.uid)}")
            add("DTSTAMP:${STAMP.format(now)}")
            add("LAST-MODIFIED:${STAMP.format(now)}")
            add("SUMMARY:${escape(task.name)}")
            if (task.note.isNotEmpty()) add("DESCRIPTION:${escape(task.note)}")
            task.due?.let { add("DUE;VALUE=DATE:${DAY.format(it)}") }
            if (task.priority != 0) add("PRIORITY:${task.priority}")
            if (task.categories.isNotEmpty()) add("CATEGORIES:${task.categories.joinToString(",", transform = ::escape)}")
            if (task.isDone) {
                add("STATUS:COMPLETED")
                add("PERCENT-COMPLETE:100")
                add("COMPLETED:${STAMP.format(task.completed ?: now)}")
            } else {
                add("STATUS:NEEDS-ACTION")
            }
            add("END:VTODO")
            add("END:VCALENDAR")
        }
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    /** The first task in [text], or null if there is none that can be understood. */
    fun read(text: String, zone: ZoneId): VTodo? {
        val fields = HashMap<String, Pair<String, String>>()
        // Alarms and time zones have fields with the same names, and are inside or beside the task.
        val inside = ArrayDeque<String>()
        for (line in unfold(text)) {
            val colon = colonOf(line)
            if (colon < 0) continue
            val name = line.substring(0, colon).substringBefore(';').uppercase()
            val parameters = line.substring(0, colon).substringAfter(';', "").uppercase()
            val value = line.substring(colon + 1)
            when (name) {
                "BEGIN" -> inside.addLast(value.trim().uppercase())
                "END" -> if (inside.removeLastOrNull() == "VTODO") break
                else -> if (inside.lastOrNull() == "VTODO") fields.putIfAbsent(name, parameters to value)
            }
        }
        fun value(name: String) = fields[name]?.second?.trim()
        val uid = value("UID")?.let(::unescape)?.ifEmpty { null } ?: return null
        val status = value("STATUS")?.uppercase()
        val completed = fields["COMPLETED"]?.let { moment(it, zone) }
        return VTodo(
            uid = uid,
            name = value("SUMMARY")?.let(::unescape).orEmpty(),
            note = value("DESCRIPTION")?.let(::unescape).orEmpty(),
            due = fields["DUE"]?.let { moment(it, zone) }?.atZone(zone)?.toLocalDate(),
            priority = value("PRIORITY")?.toIntOrNull() ?: 0,
            isDone = status == "COMPLETED" || status == null && (completed != null || value("PERCENT-COMPLETE") == "100"),
            completed = completed,
            changed = (fields["LAST-MODIFIED"] ?: fields["CREATED"] ?: fields["DTSTAMP"])?.let { moment(it, zone) },
            repeats = "RRULE" in fields || "RDATE" in fields || "RECURRENCE-ID" in fields,
        )
    }

    /** A day, a moment in UTC or one in a time zone, which without its name is taken as [zone]. */
    private fun moment(field: Pair<String, String>, zone: ZoneId): Instant? = try {
        val value = field.second.trim()
        when {
            value.length == 8 -> LocalDate.parse(value, DAY).atStartOfDay(zone).toInstant()
            value.endsWith("Z") -> LocalDateTime.parse(value.dropLast(1), TIME).toInstant(ZoneOffset.UTC)
            else -> LocalDateTime.parse(value, TIME).atZone(zoneIn(field.first) ?: zone).toInstant()
        }.takeIf { it in POSSIBLE }
    } catch (_: DateTimeException) {
        null
    }

    private fun zoneIn(parameters: String): ZoneId? {
        val name = parameters.split(';').firstOrNull { it.startsWith("TZID=") }?.substring(5)?.trim('"') ?: return null
        return ZoneId.getAvailableZoneIds().firstOrNull { it.equals(name, ignoreCase = true) }?.let(ZoneId::of)
    }

    /** The first one that is not inside quotes, as in `ATTENDEE;CN="a:b":mailto:x`. */
    private fun colonOf(line: String): Int {
        var isQuoted = false
        for ((i, c) in line.withIndex()) {
            if (c == '"') isQuoted = !isQuoted
            if (c == ':' && !isQuoted) return i
        }
        return -1
    }

    private fun unfold(text: String): List<String> =
        text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split('\n')

    /** Lines hold at most 75 bytes, and a character is never cut in half. */
    private fun fold(line: String): String {
        val folded = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < line.length) {
            val point = line.codePointAt(i)
            val size = if (point < 0x80) 1 else if (point < 0x800) 2 else if (point < 0x10000) 3 else 4
            if (bytes + size > 75) {
                folded.append("\r\n ")
                bytes = 1
            }
            folded.appendCodePoint(point)
            bytes += size
            i += Character.charCount(point)
        }
        return folded.toString()
    }

    private fun escape(text: String): String = buildString {
        for (c in text.replace("\r\n", "\n")) when {
            c == '\\' || c == ';' || c == ',' -> append('\\').append(c)
            c == '\n' -> append("\\n")
            // The format does not admit the other control characters.
            c < ' ' && c != '\t' || c == '\u007f' -> Unit
            else -> append(c)
        }
    }

    private fun unescape(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c != '\\' || i == text.length) append(c)
            else append(text[i++].let { if (it == 'n' || it == 'N') '\n' else it })
        }
    }

    /** Beyond, going to another time zone can fail, and one task would stop all the others. */
    private val POSSIBLE = Instant.parse("0001-01-01T00:00:00Z")..Instant.parse("9999-12-31T23:59:59Z")

    private val DAY = DateTimeFormatter.ofPattern("uuuuMMdd")
    private val TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss")
    private val STAMP = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
}
