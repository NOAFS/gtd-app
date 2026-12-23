// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.serializers.DayOfWeekSerializer
import kotlinx.serialization.Serializable

@Serializable
enum class Importance { ESSENTIAL, IMPORTANT, IMPROVEMENT }

@Serializable
enum class Status { ACTIVE, WAITING, PAUSED, CLOSED }

/** A period of the calendar. Weeks run from Monday to Sunday. */
@Serializable
enum class Period { DAY, WEEK, MONTH }

@Serializable
enum class IfMissed { WAITS, EXPIRES }

@Serializable
enum class Direction { DO, AVOID }

@Serializable
sealed interface Cadence {
    /** Fixed days of the week. */
    @Serializable
    data class Weekdays(val days: Set<@Serializable(with = DayOfWeekSerializer::class) DayOfWeek>) : Cadence {
        init { require(days.isNotEmpty()) { "At least one weekday is needed" } }
    }

    /** Every [n] periods, counted from [anchor]. */
    @Serializable
    data class Every(val n: Int, val unit: Period, val anchor: LocalDate) : Cadence {
        init { require(n > 0) { "n must be positive" } }
    }

    /** [n] periods after the last time it was done; due on [first] until then. */
    @Serializable
    data class AfterLast(val n: Int, val unit: Period, val first: LocalDate) : Cadence {
        init { require(n > 0) { "n must be positive" } }
    }

    /** [times] on different days within each [per], with no fixed days. */
    @Serializable
    data class Quota(val times: Int, val per: Period) : Cadence {
        init {
            require(times > 0) { "times must be positive" }
            require(per != Period.DAY) { "A quota needs a week or a month" }
        }
    }
}

@Serializable
data class Routine(
    val cadence: Cadence,
    val window: Period = Period.DAY,
    val ifMissed: IfMissed = IfMissed.WAITS,
    val direction: Direction = Direction.DO,
) {
    init {
        require(cadence !is Cadence.AfterLast || ifMissed == IfMissed.WAITS) {
            "What is counted from the last time cannot expire"
        }
        require(cadence !is Cadence.Weekdays || cadence.days.size == 1 || window == Period.DAY) {
            "Several fixed weekdays need a one-day window; use a quota instead"
        }
    }
}

/** A value that holds from a date on, so that changing it never rewrites the past. */
@Serializable
data class Since<out T>(val from: LocalDate, val value: T)

fun <T> List<Since<T>>.at(day: LocalDate): T? = filter { it.from <= day }.maxByOrNull { it.from }?.value

@Serializable
data class Action(
    val id: String,
    val name: String,
    val created: LocalDate,
    val importance: Importance = Importance.IMPORTANT,
    /** Empty for a one-off action. */
    val routine: List<Since<Routine>> = emptyList(),
    val status: List<Since<Status>> = emptyList(),
    val visibleFrom: LocalDate? = null,
    val due: LocalDate? = null,
    val minutes: Int? = null,
    val variants: Variants? = null,
) {
    fun statusAt(day: LocalDate): Status = status.at(day) ?: Status.ACTIVE
    val isRoutine: Boolean get() = routine.isNotEmpty()
}

@Serializable
data class Variants(val names: List<String>, val rule: VariantRule) {
    init { require(names.isNotEmpty()) { "At least one variant is needed" } }
}

@Serializable
sealed interface VariantRule {
    /** A, B, C and round again. A missed session does not skip a variant. */
    @Serializable
    data object InOrder : VariantRule

    /** The last variant replaces the first during one week out of every [weeks]. */
    @Serializable
    data class EveryWeeks(val weeks: Int, val anchor: LocalDate) : VariantRule {
        init { require(weeks > 1) { "weeks must be at least 2" } }
    }

    /** Always the first one unless the person picks another. */
    @Serializable
    data object ByHand : VariantRule
}

@Serializable
enum class RecordType { DONE, SKIPPED, POSTPONED, HAPPENED, UNDONE }

/**
 * Something that happened. Records are only ever added: undoing adds an [RecordType.UNDONE]
 * that names the records it cancels, so two phones can merge theirs in any order.
 */
@Serializable
data class Record(
    val id: String,
    val actionId: String,
    val type: RecordType,
    /** The day it was done, already adjusted to the hour at which the day changes. */
    val day: LocalDate,
    /** Orders records across phones; it does not rely on the clock alone. */
    val sequence: Long,
    /** First day of the occasion it belongs to; null for one-off actions. */
    val occasion: LocalDate? = null,
    val postponedTo: LocalDate? = null,
    val variant: String? = null,
    val quantity: Double? = null,
    val cancels: Set<String> = emptySet(),
)

@Serializable
data class DaySettings(
    val taskOfTheDay: Map<LocalDate, String> = emptyMap(),
    /** Days on which only the essential counts. */
    val minimumDays: Set<LocalDate> = emptySet(),
)
