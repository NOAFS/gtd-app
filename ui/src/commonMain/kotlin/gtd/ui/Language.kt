// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Cadence
import gtd.core.Consistency
import gtd.core.Direction
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Reason
import gtd.core.Routine
import gtd.core.Status
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

object Language {
    /** Spanish or, for everyone else, English. */
    var isSpanish by mutableStateOf(true)

    /** What [here] says. On a phone, the texts stay as they are written. */
    var isOnComputer by mutableStateOf(false)
}

/** Each language says its own name, for who does not understand the one in use. */
enum class LanguageChoice { SYSTEM, SPANISH, ENGLISH }

/** Lets the person use the app in another language than the rest of the system. */
interface LanguageControl {
    val chosen: LanguageChoice
    fun choose(new: LanguageChoice)
}

fun nameOf(choice: LanguageChoice) = when (choice) {
    LanguageChoice.SYSTEM -> t("Como el sistema", "Like the system")
    LanguageChoice.SPANISH -> "Español"
    LanguageChoice.ENGLISH -> "English"
}

/** Each text next to its translation, so that neither is left behind. */
fun t(es: String, en: String) = if (Language.isSpanish) es else en

/** As [t], for the texts of the app that name the phone: on a computer they say the right thing. Never with what the person wrote. */
fun here(es: String, en: String) = if (!Language.isOnComputer) t(es, en) else ON_COMPUTER.fold(t(es, en)) { text, (phone, computer) -> text.replace(phone, computer) }

private val ON_COMPUTER = listOf(
    "ste teléfono" to "ste ordenador", "el teléfono" to "el ordenador", "tro teléfono" to "tro dispositivo", "teléfonos" to "dispositivos",
    "his phone" to "his computer", "the phone" to "the computer", "nother phone" to "nother device", "phones" to "devices",
)

private val DAYS_ES = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
private val MONTHS_ES = listOf(
    "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre",
    "diciembre",
)
private val MONTHS_EN = listOf(
    "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November",
    "December",
)

fun dayName(isoDay: Int) =
    if (Language.isSpanish) DAYS_ES[isoDay - 1]
    else DayOfWeek.entries[isoDay - 1].name.lowercase().replaceFirstChar { it.uppercase() }

fun monthName(month: Int) = (if (Language.isSpanish) MONTHS_ES else MONTHS_EN)[month - 1]

/** One letter, with X for Wednesday in Spanish, as calendars do. */
fun dayLetter(isoDay: Int) = if (Language.isSpanish) "LMXJVSD"[isoDay - 1].toString() else "MTWTFSS"[isoDay - 1].toString()

fun shortDate(day: LocalDate) = t("${day.day} de ${monthName(day.month.number)}", "${day.day} ${monthName(day.month.number)}")
fun longDate(day: LocalDate) = "${dayName(day.dayOfWeek.isoDayNumber)}, ${shortDate(day)}"
fun tinyDate(day: LocalDate) = "${dayName(day.dayOfWeek.isoDayNumber).take(3)} ${day.day}"

/** A date as people say it, near [today]. */
fun relativeDate(day: LocalDate, today: LocalDate): String = when (today.daysUntil(day)) {
    0 -> t("hoy", "today")
    1 -> t("mañana", "tomorrow")
    -1 -> t("ayer", "yesterday")
    in 2..6 -> dayName(day.dayOfWeek.isoDayNumber)
    else -> shortDate(day) + if (day.year == today.year) "" else t(" de ${day.year}", " ${day.year}")
}

fun since(day: LocalDate, today: LocalDate): String = when (day.daysUntil(today)) {
    0 -> t("desde hoy", "since today")
    1 -> t("desde ayer", "since yesterday")
    in 2..6 -> t("desde el ", "since ") + dayName(day.dayOfWeek.isoDayNumber)
    else -> t("desde el ", "since ") + shortDate(day)
}

fun duration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

fun number(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

fun amount(value: Double, unit: String) = if (unit.isBlank()) number(value) else "${number(value)} $unit"

internal fun usualName(importance: Importance) = when (importance) {
    Importance.ESSENTIAL -> t("Esencial", "Essential")
    Importance.IMPORTANT -> t("Importante", "Important")
    Importance.IMPROVEMENT -> t("Mejora", "Improvement")
}

fun nameOf(status: Status) = when (status) {
    Status.ACTIVE -> t("Activo", "Active")
    Status.WAITING -> t("A la espera", "Waiting")
    Status.PAUSED -> t("En pausa", "Paused")
    Status.CLOSED -> t("Cerrado", "Closed")
}

fun nameOf(reason: Reason) = when (reason) {
    Reason.NO_TIME -> t("Faltó tiempo", "Not enough time")
    Reason.TOO_BIG -> t("Era demasiado grande", "It was too big")
    Reason.PRIORITIES_CHANGED -> t("Cambió la prioridad", "Priorities changed")
    Reason.DEPENDED_ON_OTHERS -> t("Dependía de otros", "It depended on others")
    Reason.DID_NOT_FEEL_LIKE_IT -> t("No me apetecía", "I did not feel like it")
}

fun nameOf(c: Consistency): String {
    val total = c.fulfilled + c.missed
    return t("${c.fulfilled} de $total en las últimas 4 semanas", "${c.fulfilled} of $total in the last 4 weeks")
}

private fun every(n: Int, unit: Period) = when (unit) {
    Period.DAY -> if (n == 1) t("cada día", "every day") else t("cada $n días", "every $n days")
    Period.WEEK -> if (n == 1) t("cada semana", "every week") else t("cada $n semanas", "every $n weeks")
    Period.MONTH -> if (n == 1) t("cada mes", "every month") else t("cada $n meses", "every $n months")
}

private fun amountOf(n: Int, unit: Period) = when (unit) {
    Period.DAY -> if (n == 1) t("1 día", "1 day") else t("$n días", "$n days")
    Period.WEEK -> if (n == 1) t("1 semana", "1 week") else t("$n semanas", "$n weeks")
    Period.MONTH -> if (n == 1) t("1 mes", "1 month") else t("$n meses", "$n months")
}

/** The days between one review and the next. */
internal fun describeWaits(days: List<Int>): String =
    (days.dropLast(1).joinToString(", ") + t(" y ", " and ") + amountOf(days.last(), Period.DAY)).takeIf { days.size > 1 } ?: amountOf(days.last(), Period.DAY)

fun describe(cadence: Cadence): String = when (cadence) {
    is Cadence.Weekdays -> {
        val days = cadence.days.map { it.isoDayNumber }.sorted()
        when (days) {
            (1..7).toList() -> every(1, Period.DAY)
            (1..5).toList() -> t("de lunes a viernes", "Monday to Friday")
            else -> days.joinToString(", ") { if (days.size > 2) dayName(it).take(3) else dayName(it) }
        }
    }
    is Cadence.Every -> every(cadence.n, cadence.unit)
    is Cadence.AfterLast -> if (cadence.isSpaced) t("repasos: ", "reviews: ") + describeWaits(cadence.before + cadence.n) else amountOf(cadence.n, cadence.unit) + t(" después de la última vez", " after the last time")
    is Cadence.Quota -> {
        val times = if (cadence.times == 1) t("1 vez", "once") else t("${cadence.times} veces", "${cadence.times} times")
        times + if (cadence.per == Period.WEEK) t(" por semana", " a week") else t(" al mes", " a month")
    }
}

fun describe(routine: Routine): String = listOfNotNull(
    describe(routine.cadence),
    when (routine.window) {
        Period.DAY -> null
        Period.WEEK -> t("cualquier día de la semana", "any day of the week")
        Period.MONTH -> t("cualquier día del mes", "any day of the month")
    }.takeIf { routine.cadence !is Cadence.Quota },
    when {
        routine.direction == Direction.AVOID -> t("evitar", "avoid")
        routine.ifMissed == IfMissed.EXPIRES -> t("caduca", "expires")
        else -> t("espera", "waits")
    },
).joinToString(" · ")
