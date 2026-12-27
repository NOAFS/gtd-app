// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.monthsUntil
import kotlinx.datetime.plus

/**
 * One chance to do a routine: from [start] to [end], both included. It is [excused] when the
 * routine was not in force the whole time, so not doing it never counts as a miss.
 */
data class Occasion(
    val start: LocalDate,
    val end: LocalDate,
    val times: Int = 1,
    val excused: Boolean = false,
) {
    operator fun contains(day: LocalDate) = day in start..end
}

/** The day something counts for. Before [changeHour], it still belongs to the previous day. */
fun effectiveDay(now: LocalDateTime, changeHour: Int = 4): LocalDate =
    if (now.hour < changeHour) now.date.minusDays(1) else now.date

/** Whether it comes nearly every day, or on days that nobody has fixed. */
internal val Cadence.isFrequent: Boolean
    get() = this is Cadence.Quota || this is Cadence.Weekdays && days.size > 3 || this is Cadence.Every && unit == Period.DAY && n < 3

/** When [time] comes in a day that lasts until [changeHour] of the next date. */
fun momentOf(day: LocalDate, time: LocalTime, changeHour: Int): LocalDateTime =
    LocalDateTime(if (time.hour < changeHour) day.plusDays(1) else day, time)

internal fun LocalDate.plusDays(n: Int) = plus(n, DateTimeUnit.DAY)
internal fun LocalDate.minusDays(n: Int) = minus(n, DateTimeUnit.DAY)

fun startOf(period: Period, day: LocalDate): LocalDate = when (period) {
    Period.DAY -> day
    Period.WEEK -> day.minusDays(day.dayOfWeek.isoDayNumber - 1)
    Period.MONTH -> LocalDate(day.year, day.month, 1)
}

fun endOf(period: Period, day: LocalDate): LocalDate = when (period) {
    Period.DAY -> day
    Period.WEEK -> startOf(period, day).plusDays(6)
    Period.MONTH -> startOf(period, day).plus(1, DateTimeUnit.MONTH).minusDays(1)
}

internal fun LocalDate.plusPeriods(n: Int, unit: Period): LocalDate = when (unit) {
    Period.DAY -> plusDays(n)
    Period.WEEK -> plusDays(7 * n)
    Period.MONTH -> plus(n, DateTimeUnit.MONTH)
}

/** Whether the calendar puts the routine on [day], before widening it to its window. */
private fun Cadence.fallsOn(day: LocalDate): Boolean = when (this) {
    is Cadence.Weekdays -> day.dayOfWeek in days
    is Cadence.Every -> day >= anchor && when (unit) {
        Period.DAY -> anchor.daysUntil(day) % n == 0
        Period.WEEK -> anchor.daysUntil(day) % (7 * n) == 0
        // Counted from the first of the month so that the 31st falls on the last day of short months.
        Period.MONTH -> {
            val months = startOf(Period.MONTH, anchor).monthsUntil(startOf(Period.MONTH, day))
            months % n == 0 && anchor.plus(months, DateTimeUnit.MONTH) == day
        }
    }
    is Cadence.Quota -> day == startOf(per, day)
    is Cadence.AfterLast -> false
}

/**
 * Calendar occasions of the action that overlap [from]..[to], oldest first.
 * Each one follows the routine that held when it started. An occasion paused from start to end
 * does not exist, unless it [outlastsAPause]. [Cadence.AfterLast] depends on what was done and is resolved in Agenda.kt.
 */
fun Action.occasions(from: LocalDate, to: LocalDate): List<Occasion> {
    if (!isRoutine || from > to) return emptyList()
    val found = LinkedHashMap<LocalDate, Occasion>()
    // A window can start up to a month before the first day asked for.
    var day = startOf(Period.WEEK, startOf(Period.MONTH, from))
    val last = maxOf(endOf(Period.MONTH, to), endOf(Period.WEEK, to))
    val first = routine.keys.min()
    while (day <= last) {
        val rule = routineFor(day)
        val startsHalfway = rule != null && quotaStartsHalfway(rule, day)
        if (rule != null && (startsHalfway || rule.cadence.fallsOn(day))) {
            val quota = rule.cadence as? Cadence.Quota
            val window = quota?.per ?: rule.window
            // The days before belong to the rule there was, so this one takes what is left.
            val start = if (startsHalfway) day else startOf(window, day)
            val end = endOf(window, day)
            if (start <= to && end >= from && start !in found) {
                val length = start.daysUntil(end) + 1
                val active = (0 until length).count { val d = start.plusDays(it); d >= first && statusAt(d) == Status.ACTIVE }
                if (active > 0 || rule.outlastsAPause && start >= first) found[start] = Occasion(start, end, quota?.times ?: 1, excused = startsHalfway || active < length || changesWithin(rule, start, end))
            }
        }
        day = day.plusDays(1)
    }
    return found.values.sortedBy { it.start }
}

/** Whether from [start] to [end] something else than [rule] was asked for, for example fewer times. What was done goes on counting. */
private fun Action.changesWithin(rule: Routine, start: LocalDate, end: LocalDate): Boolean {
    if (routine.size == 1 || start == end) return false
    fun isOther(one: Routine) = one.cadence != rule.cadence || one.window != rule.window || one.direction != rule.direction
    return routineFor(start)?.let(::isOther) == true || routine.any { (day, one) -> day > start && day <= end && isOther(one) }
}

/**
 * Whether something begins on [day] to be done several times a week or month, with the period
 * under way. Without this it would not be seen until the next one. If it already was so many
 * times in that same period, the new number holds from the next.
 */
private fun Action.quotaStartsHalfway(rule: Routine, day: LocalDate): Boolean {
    val per = (rule.cadence as? Cadence.Quota)?.per ?: return false
    if (day !in routine || day == startOf(per, day)) return false
    val before = routine.at(day.minusDays(1)) ?: return false
    return (before.cadence as? Cadence.Quota)?.per != per
}

/**
 * Whether it is still asked for after a pause that covered it. A bill that comes on the first of
 * the month would be lost for a whole month, while something weekly comes back by itself.
 */
private val Routine.outlastsAPause: Boolean
    get() = ifMissed == IfMissed.WAITS && cadence is Cadence.Every && when (cadence.unit) {
        Period.DAY -> cadence.n > 7
        Period.WEEK -> cadence.n > 1
        Period.MONTH -> true
    }

/** The routine in force on [day]. The first one also covers the rest of the window it began in. */
fun Action.routineFor(day: LocalDate): Routine? {
    routine.at(day)?.let { return it }
    val (from, first) = routine.minByOrNull { it.key } ?: return null
    val window = (first.cadence as? Cadence.Quota)?.per ?: first.window
    return first.takeIf { day >= startOf(window, from) }
}
