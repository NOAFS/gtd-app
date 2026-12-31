// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/** Something noted without deciding yet what it is. */
@Serializable
data class Capture(
    override val id: String,
    val text: String,
    val created: LocalDate,
    val origin: Origin = Origin.APP,
    /** Milliseconds since 1970, to keep them in the order they were written. */
    val time: Long = 0,
    /** The tags that will go to the action it becomes, as in [Action.tags]. */
    val tags: Map<String, Boolean> = emptyMap(),
) : Entity

@Serializable
enum class Origin { APP, WIDGET, SHARED, IMPORTED }

/** What goes on over time, with a name and a state that changes. */
interface Lasting : Entity {
    val name: String
    val status: Timeline<Status>
    val order: Double

    fun statusAt(day: LocalDate): Status = status.at(day) ?: Status.ACTIVE
}

/** Where actions live. */
sealed interface Place : Lasting

/** The order that puts something new after all of these. */
fun <T> Iterable<T>.orderAfter(orderOf: (T) -> Double): Double = (maxOfOrNull(orderOf) ?: 0.0) + 1

/** A part of life that never finishes. */
@Serializable
data class Area(
    override val id: String,
    override val name: String,
    /** Where the person wants it to go, in one sentence. */
    val direction: String = "",
    val parent: String? = null,
    override val status: Timeline<Status> = emptyMap(),
    override val order: Double = 0.0,
    /** What a new action in it starts giving. Changing it does not touch those there are. */
    val gain: Gain? = null,
) : Place

/** Something that takes more than one action and has an end. */
@Serializable
data class Project(
    override val id: String,
    override val name: String,
    val created: LocalDate,
    val place: String? = null,
    override val status: Timeline<Status> = emptyMap(),
    /** Only its first open action can be done next. */
    val ordered: Boolean = false,
    /** Where things stand, to pick it up again after a while. */
    val note: String = "",
    val noteDate: LocalDate? = null,
    val goals: Members = emptyMap(),
    override val order: Double = 0.0,
) : Place

@Serializable
data class Tag(override val id: String, val name: String, val order: Double = 0.0) : Entity

/** Settings shared by all the phones of a person. */
@Serializable
data class Settings(
    override val id: String = ID,
    val changeHour: Int = 4,
    val reviewDay: Int = DayOfWeek.SUNDAY.ordinal + 1,
    val outcomesPerPlan: Int = 3,
    /** Minutes available on each day of the week, from 1 for Monday. Without one there are no warnings. */
    val minutesPerDay: Map<Int, Int> = emptyMap(),
    /** Where the person wants to go, above every area. */
    val direction: String = "",
    val attributes: Boolean = false,
    val coins: Boolean = false,
    val penalties: Boolean = false,
    /** Rests, such as holidays: what stays from each day on. */
    val rests: Timeline<Rest> = emptyMap(),
    /** Why, in the words of the person, from each day on. */
    val restReasons: Timeline<String> = emptyMap(),
    /** Areas and tags that a rest pauses besides what its [Rest] says, from each day on. Without a rest they pause nothing. */
    val restPauses: Timeline<Set<String>> = emptyMap(),
    /** What was paused the last time that the person rested for each reason. */
    val restChoices: Map<String, RestChoice> = emptyMap(),
    /** Whether goals are offered. The ones there are stay, out of sight. */
    val goals: Boolean = true,
    /** Whether choosing a task of the day is offered. */
    val taskOfTheDay: Boolean = true,
    /** The routine that is done when the task of the day is, or when it advances. Null until the person says, and empty for none. */
    val taskRoutine: String? = null,
    /** Areas and tags from which a task of the day is offered, the first ones first. None if it is empty. */
    val taskOrder: List<String> = emptyList(),
    /** Areas and tags whose tasks are never offered for the day, whatever else they have. They can still be chosen. */
    val taskNever: Set<String> = emptySet(),
    /** What the person calls each [Importance], by its name in the code. */
    val importanceNames: Map<String, String> = emptyMap(),
    /** Whether to ask, on opening the app, about what ended the days before without being marked. */
    val asksUnmarked: Boolean = false,
    /** The last day about which that was asked, on any device, so that nothing is asked twice. */
    val askedUntil: LocalDate? = null,
    /** Whether what has margin goes up with the rest some days before its last chance, and not only then. */
    val risesEarly: Boolean = false,
    /** Whether the order of the person goes before the last task that advanced. */
    val orderComesFirst: Boolean = false,
    /** What was last chosen on any device about how the app looks and its calendars. A new device begins with it. */
    val look: String? = null,
    val accent: String? = null,
    val appointments: Boolean? = null,
    /** By their name and account, because each device has its own ids. */
    val hiddenCalendars: Set<String>? = null,
) : Entity {
    companion object { const val ID = "app" }
}

/** How many days before with [Settings.risesEarly]: what ends on Sunday, on Friday. */
const val DAYS_EARLY = 2

/** What a rest pauses. Versions before 0.3.9 do not know [CHOSEN], and pause nothing with it. */
@Serializable
enum class Rest { NONE, ONLY_ESSENTIAL, EVERYTHING, CHOSEN }

/** [also] are the areas and tags that are paused besides what [rest] says. */
@Serializable
data class RestChoice(val rest: Rest, val also: Set<String> = emptySet())

/** How far a plan and its review look. */
@Serializable
enum class Horizon {
    WEEK, MONTH, YEAR;

    fun start(day: LocalDate): LocalDate = when (this) {
        WEEK -> startOf(Period.WEEK, day)
        MONTH -> startOf(Period.MONTH, day)
        YEAR -> LocalDate(day.year, 1, 1)
    }

    fun next(start: LocalDate): LocalDate = when (this) {
        WEEK -> start.plusDays(7)
        MONTH -> start.plus(1, DateTimeUnit.MONTH)
        YEAR -> start.plus(1, DateTimeUnit.YEAR)
    }

    fun end(start: LocalDate): LocalDate = next(start).minusDays(1)
    fun previous(start: LocalDate): LocalDate = start(start.minusDays(1))
}

/** What was planned for a period, kept as it was planned to compare it with what happened. */
@Serializable
data class Plan(
    override val id: String,
    val outcomes: Map<String, Outcome> = emptyMap(),
    /** Actions chosen as candidates for the period. */
    val candidates: Members = emptyMap(),
    /** What was learned when looking back at it. */
    val learned: String = "",
    /** Set when its review is finished. */
    val reviewed: LocalDate? = null,
    /** The person chose to do its review before the review day. */
    val early: Boolean = false,
) : Entity {
    companion object {
        fun idOf(horizon: Horizon, day: LocalDate) = "${horizon.name.lowercase()}-${horizon.start(day)}"
    }
}

@Serializable
data class Outcome(
    val text: String,
    val order: Double = 0.0,
    /** What it comes from: a project, a goal or an outcome of a wider plan. */
    val from: String? = null,
    /** Null until the review. */
    val achieved: Boolean? = null,
    val reason: Reason? = null,
    /** The day it was added, if it was after the period had begun. */
    val addedLater: LocalDate? = null,
)

@Serializable
enum class Reason { NO_TIME, TOO_BIG, PRIORITIES_CHANGED, DEPENDED_ON_OTHERS, DID_NOT_FEEL_LIKE_IT }
