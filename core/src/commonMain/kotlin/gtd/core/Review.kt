// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/** A habit that is not working out, for the person to decide what to do with it. */
data class Struggling(val action: Action, val consistency: Consistency)

/** How full a day is, compared with the time the person said they have. */
data class Load(val day: LocalDate, val minutes: Int, val withoutEstimate: Int, val limit: Int?) {
    val isTooMuch: Boolean get() = limit != null && minutes > limit
}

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
        .let { if (today.dayOfWeek.isoDayNumber >= now.settings.reviewDay) it else it.minusDays(7) }

    val nextWeek: LocalDate = closingWeek.plusDays(7)

    val isDone: Boolean get() = now.plans[Plan.idOf(Period.WEEK, closingWeek)]?.reviewed != null

    /** Active projects in which there is nothing to do next. */
    val stalled: List<Project>
        get() = now.projects.values.filter { project ->
            isActive(project.id, project.status) &&
                open.none { it.place == project.id && it.statusAt(today) != Status.CLOSED && it.statusAt(today) != Status.PAUSED }
        }.sortedBy { it.order }

    val waiting: List<Action>
        get() = open.filter { it.statusAt(today) == Status.WAITING }.sortedBy { waitingSince(it) }

    val waitingProjects: List<Project>
        get() = now.projects.values.filter { (it.status.at(today) ?: Status.ACTIVE) == Status.WAITING }

    fun waitingSince(action: Action): LocalDate? =
        action.status.filter { it.key <= today && it.value == Status.WAITING }.keys.maxOrNull()

    /** Active areas in which nothing is moving. */
    val quietAreas: List<Area>
        get() {
            val moving = HashSet<String>()
            for (a in open) if (a.statusAt(today) == Status.ACTIVE) now.placesAbove(a.place).mapTo(moving) { it.id }
            return now.areas.values.filter { it.id !in moving && isActive(it.id, it.status) }.sortedBy { it.order }
        }

    /** Habits that came out less than half of the times in the last four weeks. */
    val struggling: List<Struggling>
        get() = open.filter { it.isRoutine && it.statusAt(today) == Status.ACTIVE }.mapNotNull { action ->
            if (action.routineFor(today)?.ifMissed != IfMissed.EXPIRES) return@mapNotNull null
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

    /** Whether [day] is precisely when it has to be done. What has a wider window can go on any day. */
    private fun asksFor(action: Action, day: LocalDate): Boolean {
        val rule = action.routineFor(day) ?: return action.due == day
        return rule.direction == Direction.DO && action.occasions(day, day).any { it.start == it.end }
    }

    private fun isActive(id: String, own: Timeline<Status>) =
        (own.at(today) ?: Status.ACTIVE) == Status.ACTIVE && now.placesAbove(id).all { place ->
            val status = when (place) {
                is Project -> place.status
                is Area -> place.status
                else -> emptyMap()
            }
            (status.at(today) ?: Status.ACTIVE) == Status.ACTIVE
        }
}
