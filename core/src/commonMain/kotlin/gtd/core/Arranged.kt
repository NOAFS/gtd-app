// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot

/** An area, a goal or a project, and how deep it is inside others. */
data class Nested(val place: Lasting, val depth: Int)

/** Areas with what they contain below them. Those that lost their area are at the top. */
fun Snapshot.tree(withProjects: Boolean = true): List<Nested> {
    val found = ArrayList<Nested>()
    val seen = HashSet<String>()
    fun add(area: Area, depth: Int) {
        if (!seen.add(area.id)) return
        found += Nested(area, depth)
        if (withProjects) {
            if (settings.goals) goals.values.filter { it.place == area.id }.sortedBy { it.order }.forEach { found += Nested(it, depth + 1) }
            projects.values.filter { it.place == area.id }.sortedBy { it.order }.forEach { found += Nested(it, depth + 1) }
        }
        areas.values.filter { it.parent == area.id }.sortedBy { it.order }.forEach { add(it, depth + 1) }
    }
    areas.values.filter { it.parent == null || it.parent !in areas }.sortedBy { it.order }.forEach { add(it, 0) }
    // Two phones may have put areas inside each other. Show them rather than hide them.
    areas.values.forEach { add(it, 0) }
    if (withProjects) {
        if (settings.goals) goals.values.filter { it.place == null || it.place !in areas }.sortedBy { it.order }.forEach { found += Nested(it, 0) }
        projects.values.filter { it.place == null || it.place !in areas }.sortedBy { it.order }.forEach { found += Nested(it, 0) }
    }
    return found
}

/** What is in [place] or, if it is null, in none that still exists. */
fun Snapshot.actionsAt(place: String?): List<Action> = actions.values
    .filter { if (place == null) place(it.place) == null else it.place == place }
    .sortedWith(compareBy({ it.order }, { it.created }))

/** What is still to be done in [place], or in none, in the order of its screen. */
fun Snapshot.movableFrom(place: String?): List<Action> =
    actionsAt(place).filter { it.isRoutine || Agenda.isOpen(it, records) }.sortedBy { it.isRoutine }

fun Snapshot.countLoose(): Int = movableFrom(null).size

/** Where something moves one step up, or [down]. Only it changes, and not its neighbours. Null if it is already at the end. */
fun orderToMove(orders: List<Double>, at: Int, down: Boolean): Double? = when {
    at !in orders.indices || at == (if (down) orders.lastIndex else 0) -> null
    down -> if (at + 2 > orders.lastIndex) orders.last() + 1 else (orders[at + 1] + orders[at + 2]) / 2
    else -> if (at < 2) orders[0] - 1 else (orders[at - 2] + orders[at - 1]) / 2
}

/** The order that moves [one] one step up, or [down], on its screen. Null if it cannot go further. */
fun Snapshot.orderToMove(one: Entity, down: Boolean): Double? {
    fun <T : Entity> among(list: List<T>, order: (T) -> Double) = orderToMove(list.map(order), list.indexOfFirst { it.id == one.id }, down)
    return when (one) {
        is Project -> among(projects.values.filter { it.place == one.place }.sortedBy { it.order }) { it.order }
        is Area -> among(areas.values.filter { it.parent == one.parent }.sortedBy { it.order }) { it.order }
        is Action -> among(actionsAt(place(one.place)?.id).filter { it.isRoutine == one.isRoutine && (it.isRoutine || Agenda.isOpen(it, records)) }) { it.order }
        else -> null
    }
}
