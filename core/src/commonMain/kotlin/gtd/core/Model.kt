// SPDX-License-Identifier: GPL-3.0-or-later
@file:UseSerializers(DaySerializer::class)

package gtd.core

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.serializers.DayOfWeekSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** Something with an identity that people create and change. Default values must never change. */
interface Entity { val id: String }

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

    /**
     * [n] periods after the last time it was done; due on [first] until then. With [before] it is
     * for reviewing what one learns: the first waits are those days, one after each time it is done
     * from [first] on, and only then [n]. A version that does not know [before] still repeats it.
     */
    @Serializable
    data class AfterLast(val n: Int, val unit: Period, val first: LocalDate, val before: List<Int> = emptyList()) : Cadence {
        init {
            require(n > 0 && before.all { it > 0 }) { "Every wait must be positive" }
            require(before.isEmpty() || unit == Period.DAY) { "Waits that grow are counted in days" }
        }

        val isSpaced: Boolean get() = before.isNotEmpty()

        /** How long it waits after being done [times] times. */
        internal fun waitAfter(times: Int): Int = before.getOrNull(maxOf(times, 1) - 1) ?: n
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

    /** Whether it can be done on several days. */
    val isWide: Boolean get() = window != Period.DAY || cadence is Cadence.Quota
}

/** Values that hold from a date on, so that changing one never rewrites the past. */
typealias Timeline<T> = Map<LocalDate, T>

fun <T> Timeline<T>.at(day: LocalDate): T? {
    // Asked for each day of years, so it creates nothing.
    var from: LocalDate? = null
    for (key in keys) if (key <= day && (from == null || key > from)) from = key
    return from?.let(::getValue)
}

/** A set stored one element at a time, so that two phones can each add their own. */
typealias Members = Map<String, Boolean>

fun membersOf(vararg ids: String): Members = ids.associateWith { true }

@Serializable
data class Action(
    override val id: String,
    val name: String,
    val created: LocalDate,
    val importance: Importance = Importance.IMPORTANT,
    /** Empty for a one-off action. */
    val routine: Timeline<Routine> = emptyMap(),
    val status: Timeline<Status> = emptyMap(),
    val visibleFrom: LocalDate? = null,
    val due: LocalDate? = null,
    /** When in the day. The phones where the person wants reminders give one then. */
    val time: LocalTime? = null,
    val minutes: Int? = null,
    val variants: Variants? = null,
    /** The project or area it lives in. */
    val place: String? = null,
    val note: String = "",
    /** Who or what it waits for, when its status is [Status.WAITING]. */
    val waitingFor: String = "",
    val tags: Members = emptyMap(),
    val steps: Map<String, Step> = emptyMap(),
    /** Goals it helps, besides the place it lives in. */
    val goals: Members = emptyMap(),
    /** What it gives when it is done, if the person uses attributes or coins. */
    val gains: Timeline<Gain> = emptyMap(),
    val order: Double = 0.0,
    /** What to note each time it is done. */
    val measures: Map<String, Measure> = emptyMap(),
    /** Other times at which to give a reminder, such as «16:00». Without [time] they say nothing. */
    val alsoAt: Members = emptyMap(),
    /** Noted with a date, so it already counts on its day, and nobody has said yet that it is fine like that. */
    val inInbox: Boolean = false,
) : Entity {
    /** The reminders besides the one of [time], in order. What cannot be read comes from a newer version. */
    val otherTimes: List<LocalTime>
        get() = if (time == null || alsoAt.isEmpty()) emptyList()
        else alsoAt.keys.mapNotNull { runCatching { LocalTime.parse(it) }.getOrNull() }.filter { it != time }.distinct().sorted()

    /** Changes its time. Without it, the first of the other reminders takes its place. */
    fun at(new: LocalTime?): Action {
        val others = otherTimes
        val now = new ?: others.firstOrNull()
        return copy(time = now, alsoAt = others.filter { it != now }.associate { "$it" to true })
    }

    /** Changes one of the [otherTimes], or adds one if there is no [old], or takes it away if there is no [new]. */
    fun alsoAt(old: LocalTime?, new: LocalTime?): Action =
        copy(alsoAt = (otherTimes - setOfNotNull(old) + listOfNotNull(new)).filter { it != time }.associate { "$it" to true })

    /** Those that are asked for, in order. */
    val measuresAsked: List<Pair<String, Measure>>
        get() = measures.entries.filter { !it.value.retired }.sortedWith(compareBy({ it.value.order }, { it.key })).map { it.key to it.value }

    /** What is noted if the person says nothing. */
    val usualValues: Map<String, Double>
        get() = measuresAsked.mapNotNull { (key, m) -> m.usualValue?.let { key to it } }.toMap()

    /** Whether something has to be said when it is done. If all there is to note has a usual value, a touch is enough. */
    val asks: Boolean get() = measures.values.any { !it.retired && it.usualValue == null }

    fun statusAt(day: LocalDate): Status = status.at(day) ?: Status.ACTIVE
    val isRoutine: Boolean get() = routine.isNotEmpty()
}

@Serializable
data class Step(
    val name: String,
    val order: Double = 0.0,
    val done: Boolean = false,
    /** The first day of the occasion it was ticked for. In a routine it says nothing of the others. */
    val occasion: LocalDate? = null,
)

@Serializable
data class Variants(val names: List<String>, val rule: VariantRule) {
    init { require(names.isNotEmpty()) { "At least one variant is needed" } }
}

@Serializable
sealed interface VariantRule {
    /** A, B, C and round again. A missed session does not skip a variant. */
    @Serializable
    data object InOrder : VariantRule

    /** The last variant replaces the others, which go in order, during one week out of every [weeks]. */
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
    /** Only until version 0.3.24, and nothing uses it. Without it those records could not be read. See docs/converter.md. */
    val quantity: Double? = null,
    val cancels: Set<String> = emptySet(),
    /** What was noted, by the key of its [Measure]. What was left blank is missing, not zero. */
    val measures: Map<String, @Serializable(with = NumberSerializer::class) Double> = emptyMap(),
    val note: String = "",
)

/** What was chosen for one day. Its id is the date. */
@Serializable
data class DayChoice(
    override val id: String,
    val task: String? = null,
    /** A day on which only the essential counts. */
    val minimum: Boolean = false,
    /** The tasks in which some progress was made that day. They stay open, but ask for nothing more until the next. */
    val advanced: Members = emptyMap(),
    /** The record of the routine that was marked with the task of the day, to be able to take it back. */
    val mark: String? = null,
) : Entity
