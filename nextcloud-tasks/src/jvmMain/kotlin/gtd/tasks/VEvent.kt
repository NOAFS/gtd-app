// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** An appointment, in the time of this computer. One of whole days goes from midnight to midnight. */
data class Event(val name: String, val begin: LocalDateTime, val end: LocalDateTime, val isWholeDay: Boolean) {
    /** Whether some of it is on [day]. One that ends at midnight does not reach the next day. */
    fun isOn(day: LocalDate): Boolean =
        begin < day.plusDays(1).atStartOfDay() && (end > day.atStartOfDay() || begin == end && begin.toLocalDate() == day)

    /** When it begins on [day], or null if it was already going on or takes the whole day. */
    fun from(day: LocalDate): LocalTime? = begin.takeIf { !isWholeDay && it.toLocalDate() == day }?.toLocalTime()

    /** When it ends on [day], or null if it goes on after or takes the whole day. */
    fun to(day: LocalDate): LocalTime? = end.takeIf { !isWholeDay && it.toLocalDate() == day }?.toLocalTime()
}

/**
 * The appointments in [text], in the format iCalendar. Each repetition has to be there as one more, as
 * servers give them if they are asked to. Those called off are left out, and those that someone with
 * one of the addresses [mine] has declined.
 */
internal fun eventsIn(text: String, zone: ZoneId, mine: Set<String> = emptySet()): List<Event> {
    val events = ArrayList<Event>()
    var fields = HashMap<String, Pair<String, String>>()
    var isDeclined = false
    // Alarms have fields with the same names, and are inside.
    val inside = ArrayDeque<String>()
    for (line in ICalendar.unfold(text)) {
        val colon = ICalendar.colonOf(line)
        if (colon < 0) continue
        val name = line.substring(0, colon).substringBefore(';').uppercase()
        val parameters = line.substring(0, colon).substringAfter(';', "").uppercase()
        val value = line.substring(colon + 1).trim()
        when {
            name == "BEGIN" -> {
                inside.addLast(value.uppercase())
                if (inside.last() == EVENT) {
                    fields = HashMap()
                    isDeclined = false
                }
            }
            name == "END" -> if (inside.removeLastOrNull() == EVENT && !isDeclined) eventOf(fields, zone)?.let(events::add)
            inside.lastOrNull() != EVENT -> Unit
            name == "ATTENDEE" -> if ("PARTSTAT=DECLINED" in parameters.split(';') && value.lowercase() in mine) isDeclined = true
            else -> fields.putIfAbsent(name, parameters to value)
        }
    }
    return events
}

private const val EVENT = "VEVENT"

private fun eventOf(fields: Map<String, Pair<String, String>>, zone: ZoneId): Event? {
    // Without its repetitions, it is not known when it is.
    if ("RRULE" in fields || fields["STATUS"]?.second.equals("CANCELLED", ignoreCase = true)) return null
    val start = fields["DTSTART"] ?: return null
    fun local(field: Pair<String, String>) = ICalendar.moment(field, zone)?.atZone(zone)?.toLocalDateTime()
    val begin = local(start) ?: return null
    val isWholeDay = start.second.length == 8
    val shortest = if (isWholeDay) begin.plusDays(1) else begin
    val end = fields["DTEND"]?.let(::local) ?: fields["DURATION"]?.let { lengthOf(it.second) }?.let { begin.plus(it) }
    return Event(fields["SUMMARY"]?.second?.let(ICalendar::unescape)?.replace('\n', ' ')?.trim().orEmpty(), begin, maxOf(end ?: shortest, shortest), isWholeDay)
}

/** Such as P1D, PT1H30M or P2W, which Java does not know. */
private fun lengthOf(text: String): Duration? = try {
    if (text.endsWith("W", ignoreCase = true)) Duration.ofDays(7 * text.filter { it.isDigit() }.toLong().coerceAtMost(1000)) else Duration.parse(text).takeIf { it < Duration.ofDays(7000) }
} catch (_: DateTimeException) {
    null
} catch (_: NumberFormatException) {
    null
}
