// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

private const val DAYS_TO_GO_ON = 7

/** What the person can choose with a touch as the task of [day]: the one to go on with, or the first one by the order. */
fun Snapshot.offeredTask(day: LocalDate): Action? = if (settings.taskOfTheDay) taskToGoOnWith(day) ?: taskByOrder(day) else null

/** The last task that advanced in the days before [day], if it is still open. */
fun Snapshot.taskToGoOnWith(day: LocalDate): Action? = (1..DAYS_TO_GO_ON).firstNotNullOfOrNull { back ->
    days[day.minus(back, DateTimeUnit.DAY).toString()]?.advanced?.keys?.firstNotNullOfOrNull { id -> actionsInPlace.firstOrNull { it.id == id } }
}?.takeIf { Agenda.isOpen(it, records) && it.statusAt(day) == Status.ACTIVE && !isNeverOffered(it) }

private fun Snapshot.isNeverOffered(action: Action) = settings.taskNever.isNotEmpty() && areasAndTags(action).any { it in settings.taskNever }

private fun Snapshot.areasAndTags(action: Action) = idsAbove(action.place) + action.tags.filterValues { it }.keys

/**
 * The task of the day that comes first in the order of areas and tags of the person, or null if
 * there is no order or nothing of what is in it can be done. The oldest one wins within each.
 */
fun Snapshot.taskByOrder(day: LocalDate): Action? {
    val order = settings.taskOrder.withIndex().associate { (i, id) -> id to i }
    if (order.isEmpty()) return null
    fun rank(action: Action): Int? = areasAndTags(action).mapNotNull { order[it] }.minOrNull()
    return (agenda.today(day).pending.map { it.action }.filter { !it.isRoutine } + agenda.next(day))
        .filterNot(::isNeverOffered)
        .mapNotNull { action -> rank(action)?.let { it to action } }
        .minWithOrNull(compareBy({ it.first }, { it.second.created }, { it.second.order }, { it.second.id }))?.second
}
