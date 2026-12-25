// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber

/** A habit that is not working out, for the person to decide what to do with it. */
data class Struggling(val action: Action, val consistency: Consistency)

/** How full a day is, compared with the time the person said they have. */
data class Load(val day: LocalDate, val minutes: Int, val withoutEstimate: Int, val limit: Int?) {
    val isTooMuch: Boolean get() = limit != null && minutes > limit
}

/** What several plans have in common, with averages for each one. */
data class Pattern(
    val plans: Int,
    val planned: Double,
    val achieved: Double,
    /** The usual reason when something does not work out, if there is one. */
    val reason: Reason?,
    val reasonTimes: Int,
    val failed: Int,
)

private fun startOfPlan(id: String, horizon: Horizon): LocalDate? {
    val prefix = horizon.name.lowercase() + "-"
    return if (id.startsWith(prefix)) runCatching { LocalDate.parse(id.removePrefix(prefix)) }.getOrNull() else null
}

/** Those of [plan] that are still to be done. */
fun Snapshot.candidates(plan: Plan): List<Action> =
    plan.candidates.keys.mapNotNull { actions[it] }.filter { !it.isRoutine && Agenda.isOpen(it, records) }
        .sortedWith(compareBy({ it.importance }, { it.order }, { it.id }))

/** What the reviews show. Everything is computed from [now] as it stands on [today]. */
class Review(private val now: Snapshot, private val today: LocalDate) {
    private val open: List<Action> by lazy {
        now.actionsInPlace.filter { it.isRoutine || Agenda.isOpen(it, now.records) }
    }

    /**
     * The week a review closes: this one from the review day on, and the last one before. So a
     * review done late, on Monday, still looks at the week that has just ended.
     */
    val closingWeek: LocalDate = startOf(Period.WEEK, today)
        .let { if (daysToReview <= 0 || now.plans[Plan.idOf(Horizon.WEEK, it)]?.early == true) it else it.minusDays(7) }

    /** How many days are left until the review day of this week, or have passed if it is negative. */
    private val daysToReview: Int get() = now.settings.reviewDay - today.dayOfWeek.isoDayNumber

    /** Whether the review of this week can be done before its day: only just before, and with the last one closed. */
    val canBeEarly: Boolean
        get() = daysToReview in 1..2 && closingWeek < startOf(Period.WEEK, today) && !isDue(Horizon.WEEK) &&
            now.actions.values.any { it.created <= today }

    /** Whether Today should mention it: on its day and a little after. Later it would only weigh. */
    val isTimely: Boolean
        get() = isDue(Horizon.WEEK) && closingWeek.plusDays(now.settings.reviewDay - 1).daysUntil(today) <= 2

    val nextWeek: LocalDate = closingWeek.plusDays(7)

    /** Whether the week it closes ended some days ago, so that the next one has already begun. */
    val isLate: Boolean get() = nextWeek <= today

    /** The week whose plan is in force. Once this one is closed, it is already the next. */
    val currentWeek: LocalDate get() = if (isDone) nextWeek else startOf(Period.WEEK, today)

    val isDone: Boolean get() = isDone(Horizon.WEEK)

    /**
     * The period that a review closes. A month or a year is closed by the first weekly review
     * whose week ends after it, so that it is complete and does not need another appointment.
     */
    fun closing(horizon: Horizon): LocalDate =
        if (horizon == Horizon.WEEK) closingWeek else horizon.previous(horizon.start(nextWeek))

    fun isDone(horizon: Horizon) = now.plans[Plan.idOf(horizon, closing(horizon))]?.reviewed != null

    /** Whether there is a period to look back at, and nobody has done it yet. */
    fun isDue(horizon: Horizon): Boolean {
        val end = horizon.end(closing(horizon))
        return !isDone(horizon) && now.actions.values.any { it.created <= end }
    }

    private fun plans(horizon: Horizon) = now.plans.values
        .mapNotNull { plan -> startOfPlan(plan.id, horizon)?.let { it to plan } }.sortedByDescending { it.first }.toList()

    /** What was learned in the shorter periods inside the one that is being closed. */
    fun lessons(horizon: Horizon): List<Pair<LocalDate, String>> {
        val inner = Horizon.entries.getOrNull(horizon.ordinal - 1) ?: return emptyList()
        val start = closing(horizon)
        // A week belongs to the month in which it ends.
        return plans(inner).filter { (day, plan) -> inner.end(day) in start..horizon.end(start) && plan.learned.isNotBlank() }
            .map { (day, plan) -> day to plan.learned }.reversed()
    }

    /** What the last plans have in common. Null until there are at least four to compare. */
    fun pattern(horizon: Horizon): Pattern? {
        val last = plans(horizon).map { it.second }.filter { it.reviewed != null && it.outcomes.isNotEmpty() }.take(8)
        if (last.size < 4) return null
        val outcomes = last.flatMap { it.outcomes.values }
        val failed = outcomes.filter { it.achieved != true }
        val reason = failed.mapNotNull { it.reason }.groupingBy { it }.eachCount().maxByOrNull { it.value }
        return Pattern(
            plans = last.size,
            planned = outcomes.size.toDouble() / last.size,
            achieved = (outcomes.size - failed.size).toDouble() / last.size,
            reason = reason?.key?.takeIf { reason.value * 2 >= failed.size && reason.value >= 3 },
            reasonTimes = reason?.value ?: 0,
            failed = failed.size,
        )
    }

    /** Goals in force, with those that still have to be made concrete at the end. */
    val goals: List<Goal>
        get() = now.goals.values.filter { goal ->
            now.settings.goals && goal.statusAt(today) == Status.ACTIVE && (goal.place == null || isActive(goal.place))
        }.sortedWith(compareBy({ it.current == null }, { it.current?.value?.checkOn ?: LocalDate(9999, 1, 1) }, { it.order }))

    /** How many times something that helps [goal] was done, and how many different things. */
    fun helped(goal: Goal, from: LocalDate, to: LocalDate): Pair<Int, Int> {
        val done = now.actions.values.filter { now.helps(it, goal.id) }.map { action ->
            now.records.of(action.id).filter { it.type == RecordType.DONE && it.day in from..to }.distinctBy { it.day }.size
        }.filter { it > 0 }
        return done.sum() to done.size
    }

    /** Active projects in which there is nothing to do next. */
    val stalled: List<Project>
        get() = now.projects.values.filter { project ->
            isActive(project.id) &&
                open.none { it.place == project.id && it.statusAt(today) != Status.CLOSED && it.statusAt(today) != Status.PAUSED }
        }.sortedBy { it.order }

    /** Tasks that have advanced on several of the last days and are still open. Perhaps the next step is not clear. */
    val dragging: List<Action>
        get() {
            val times = (0 until DRAGGING_DAYS).flatMap { back ->
                now.days[today.minusDays(back).toString()]?.advanced?.filterValues { it }?.keys.orEmpty()
            }.groupingBy { it }.eachCount()
            return open.filter { (times[it.id] ?: 0) >= DRAGGING_TIMES && !it.isRoutine && it.statusAt(today) == Status.ACTIVE }
        }

    val waiting: List<Action>
        get() = open.filter { it.statusAt(today) == Status.WAITING }.sortedBy { waitingSince(it) }

    val waitingProjects: List<Project>
        get() = now.projects.values.filter { it.statusAt(today) == Status.WAITING }

    fun waitingSince(action: Action): LocalDate? =
        action.status.filter { it.key <= today && it.value == Status.WAITING }.keys.maxOrNull()

    /** Active areas in which nothing is moving. */
    val quietAreas: List<Area>
        get() {
            val moving = HashSet<String>()
            for (a in open) if (a.statusAt(today) == Status.ACTIVE) now.placesAbove(a.place).mapTo(moving) { it.id }
            return now.areas.values.filter { it.id !in moving && isActive(it.id) }.sortedBy { it.order }
        }

    /** Habits that came out less than half of the times in the last four weeks. */
    val struggling: List<Struggling>
        get() = open.filter { it.isRoutine && it.statusAt(today) == Status.ACTIVE }.mapNotNull { action ->
            if (action.routineFor(today)?.ifMissed != IfMissed.EXPIRES) return@mapNotNull null
            // The first days say little, and a habit deserves some time.
            if (action.routine.keys.min() > today.minusDays(14)) return@mapNotNull null
            val c = now.agenda.consistency(action, today.minusDays(28), today, today)
            val counted = c.fulfilled + c.missed
            Struggling(action, c).takeIf { counted >= 3 && c.fulfilled * 2 < counted }
        }

    /** What was finished between two days, once each. */
    fun finished(from: LocalDate, to: LocalDate): List<Action> {
        val ids = now.records.all.filter { it.type == RecordType.DONE && it.day in from..to }.mapTo(HashSet()) { it.actionId }
        return now.actions.values.filter { it.id in ids && !it.isRoutine }
    }

    fun load(day: LocalDate, candidate: Action? = null): Load {
        val actions = if (candidate == null) open else open.filter { it.id != candidate.id } + candidate
        val asked = actions.filter { it.statusAt(day) == Status.ACTIVE && asksFor(it, day) }
        return Load(
            day,
            asked.sumOf { it.minutes ?: 0 },
            asked.count { it.minutes == null },
            now.settings.minutesPerDay[day.dayOfWeek.isoDayNumber],
        )
    }

    /**
     * The days that [action] leaves over the time there is: those of a week in a routine, and its date
     * in a one-off action. If [isNew], only those that it makes worse than they already are.
     */
    fun overloadedBy(action: Action, isNew: Boolean = true): List<Load> {
        val days = if (action.isRoutine) (0..6).map { today.plusDays(it) } else listOfNotNull(action.due?.takeIf { it >= today })
        return days.mapNotNull { day ->
            val before = if (isNew) load(day) else load(day, action.copy(minutes = null))
            load(day, action).takeIf { it.isTooMuch && it.minutes > before.minutes }
        }
    }

    /** Whether [day] is precisely when it has to be done. What has a wider window can go on any day. */
    private fun asksFor(action: Action, day: LocalDate): Boolean {
        val rule = action.routineFor(day) ?: return action.due == day
        return rule.direction == Direction.DO && action.occasions(day, day).any { it.start == it.end }
    }

    /** Whether the place and all those above it are under way. */
    private fun isActive(place: String) = now.placesAbove(place).all { it.statusAt(today) == Status.ACTIVE }

    private companion object {
        const val DRAGGING_DAYS = 14
        const val DRAGGING_TIMES = 3
    }
}
