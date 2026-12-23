// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.todoist

import gtd.core.Cadence
import gtd.core.Period
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

private val DAYS = mapOf(
    DayOfWeek.MONDAY to listOf("mon", "monday", "lun", "lunes"),
    DayOfWeek.TUESDAY to listOf("tue", "tues", "tuesday", "mar", "martes"),
    DayOfWeek.WEDNESDAY to listOf("wed", "weds", "wednesday", "mie", "miercoles"),
    DayOfWeek.THURSDAY to listOf("thu", "thur", "thurs", "thursday", "jue", "jueves"),
    DayOfWeek.FRIDAY to listOf("fri", "friday", "vie", "viernes"),
    DayOfWeek.SATURDAY to listOf("sat", "saturday", "sab", "sabado"),
    DayOfWeek.SUNDAY to listOf("sun", "sunday", "dom", "domingo"),
).flatMap { (day, names) -> names.map { it to day } }.toMap()

private val WORKDAYS = DayOfWeek.entries.toSet() - setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

private val UNITS = mapOf(
    "day" to Period.DAY, "days" to Period.DAY, "dia" to Period.DAY, "dias" to Period.DAY,
    "week" to Period.WEEK, "weeks" to Period.WEEK, "semana" to Period.WEEK, "semanas" to Period.WEEK,
    "month" to Period.MONTH, "months" to Period.MONTH, "mes" to Period.MONTH, "meses" to Period.MONTH,
)

private val MONTHS = listOf(
    listOf("jan", "january", "ene", "enero"), listOf("feb", "february", "febrero"), listOf("mar", "march", "marzo"),
    listOf("apr", "april", "abr", "abril"), listOf("may", "mayo"), listOf("jun", "june", "junio"), listOf("jul", "july", "julio"),
    listOf("aug", "august", "ago", "agosto"), listOf("sep", "sept", "september", "septiembre"), listOf("oct", "october", "octubre"),
    listOf("nov", "november", "noviembre"), listOf("dec", "december", "dic", "diciembre"),
).flatMapIndexed { i, names -> names.map { it to i + 1 } }.toMap()

private val NUMBERS = mapOf(
    "other" to 2, "second" to 2, "two" to 2, "dos" to 2, "three" to 3, "third" to 3, "tres" to 3, "four" to 4, "cuatro" to 4,
)

private val TIME = Regex("""\b(at|a las?|@)\s*\d{1,2}([:.h]\d{2})?\s*(am|pm|h)?\b|\b\d{1,2}:\d{2}\s*(am|pm)?|\b\d{1,2}\s*(am|pm)\b""")

/**
 * Understands how Todoist writes the common repetitions, in English and Spanish. [due] is the next
 * date and fixes on which days it falls. Null when it is not sure: a wrong guess would be worse.
 */
fun readRepetition(text: String, due: LocalDate): Cadence? {
    val afterLast = Regex("""\bevery\s*!|\bcada\s*!|\bafter\b""").containsMatchIn(text.lowercase())
    val clean = plain(text).replace(TIME, " ").replace("!", " ").replace(Regex("\\s+"), " ").trim()
    if (Regex("""\b(until|starting|from|for|hasta|desde|durante|empezando)\b""").containsMatchIn(clean)) return null
    val rest = clean.removePrefix("after ").let { t ->
        Regex("""^(every|ev|each|cada|todos los|todas las)\s*""").find(t)?.let { t.substring(it.range.last + 1) }
            ?: when (t) {
                "daily", "diariamente", "a diario" -> "day"
                "weekly", "semanalmente" -> "week"
                "monthly", "mensualmente" -> "month"
                "yearly", "anualmente" -> "year"
                else -> return null
            }
    }.trim()

    fun every(n: Int, unit: Period): Cadence? = when {
        n < 1 -> null
        afterLast -> Cadence.AfterLast(n, unit, due)
        else -> Cadence.Every(n, unit, due)
    }

    when (rest) {
        "weekday", "workday", "dia laborable", "dias laborables", "dia de diario" -> return Cadence.Weekdays(WORKDAYS)
        "weekend", "fin de semana", "fines de semana" -> return Cadence.Weekdays(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))
        "year", "ano", "anos" -> return every(12, Period.MONTH)
        "quarter", "trimestre" -> return every(3, Period.MONTH)
        "morning", "afternoon", "evening", "night", "manana", "tarde", "noche", "mananas", "tardes", "noches" -> return every(1, Period.DAY)
    }
    UNITS[rest]?.let { return every(1, it) }

    val words = rest.split(' ')
    if (words.size == 2) {
        val n = words[0].toIntOrNull() ?: NUMBERS[words[0]]
        if (n != null) {
            UNITS[words[1]]?.let { return every(n, it) }
            if (words[1] in setOf("years", "year", "anos", "ano")) return every(12 * n, Period.MONTH)
        }
    }
    val days = rest.split(Regex("""\s*(?:,|\band\b|\by\b|&)\s*|\s+""")).filter { it.isNotEmpty() && it != "el" && it != "los" }
    if (days.isNotEmpty() && days.all { it in DAYS || it.removeSuffix("s") in DAYS }) {
        return Cadence.Weekdays(days.mapTo(HashSet()) { DAYS[it] ?: DAYS.getValue(it.removeSuffix("s")) })
    }
    // A day of the month, such as «every 15th».
    val dayOfMonth = Regex("""^(?:dia )?(\d{1,2})(?:st|nd|rd|th)?(?: de cada mes)?$""").find(rest)?.groupValues?.get(1)?.toInt()
    if (dayOfMonth != null && dayOfMonth == due.day) return every(1, Period.MONTH)
    // A day of the year, such as a birthday.
    val day = words.firstNotNullOfOrNull { Regex("^(\\d{1,2})(?:st|nd|rd|th)?$").find(it)?.groupValues?.get(1)?.toInt() }
    val month = words.firstNotNullOfOrNull(MONTHS::get)
    if (words.count { it != "de" } == 2 && day == due.day && month == due.month.number) return every(12, Period.MONTH)
    return null
}

internal fun plain(text: String) = text.lowercase().map { "aeioun"["áéíóúñ".indexOf(it).takeIf { i -> i >= 0 } ?: return@map it] }.joinToString("")
