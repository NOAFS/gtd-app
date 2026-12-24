// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate

/**
 * The task of the day that comes first in the order of areas and tags of the person, or null if
 * there is no order or nothing of what is in it can be done. The oldest one wins within each.
 */
fun Snapshot.taskByOrder(day: LocalDate): Action? {
    val order = settings.taskOrder.withIndex().associate { (i, id) -> id to i }
    if (order.isEmpty()) return null
    fun rank(action: Action): Int? = (idsAbove(action.place) + action.tags.filterValues { it }.keys).mapNotNull { order[it] }.minOrNull()
    return (agenda.today(day).pending.map { it.action }.filter { !it.isRoutine } + agenda.next(day))
        .mapNotNull { action -> rank(action)?.let { it to action } }
        .minWithOrNull(compareBy({ it.first }, { it.second.created }, { it.second.order }, { it.second.id }))?.second
}
