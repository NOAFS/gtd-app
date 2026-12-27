// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate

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

/** Something that is inside a place, and how deep. */
data class Inside(val entity: Entity, val depth: Int)

/** Everything in the area [id], also what is done or closed, each thing below the one it is in. */
fun Snapshot.inside(id: String): List<Inside> {
    val found = ArrayList<Inside>()
    val seen = hashSetOf(id)
    fun add(place: String, depth: Int) {
        actionsAt(place).forEach { found += Inside(it, depth) }
        goalsIn(place).forEach { found += Inside(it, depth) }
        for (inner in projectsIn(place) + areasIn(place)) {
            // Two phones may have put areas inside each other.
            if (!seen.add(inner.id)) continue
            found += Inside(inner, depth)
            add(inner.id, depth + 1)
        }
    }
    add(id, 0)
    return found
}

/** What is in [place] or, if it is null, in none that still exists. */
fun Snapshot.actionsAt(place: String?): List<Action> = actions.values
    .filter { if (place == null) place(it.place) == null else it.place == place }
    .sortedWith(compareBy({ it.order }, { it.created }))

/** What is still to be done in [place], or in none, in the order of its screen. */
fun Snapshot.movableFrom(place: String?): List<Action> =
    actionsAt(place).filter { it.isRoutine || Agenda.isOpen(it, records) }.sortedBy { it.isRoutine }

/** Whether [action] is also in the inbox. Once it is done or closed there is nothing to decide. */
fun Snapshot.isInInbox(action: Action, today: LocalDate): Boolean =
    action.inInbox && action.statusAt(today) != Status.CLOSED && (action.isRoutine || Agenda.isOpen(action, records))

fun Snapshot.countLoose(): Int = movableFrom(null).size

/**
 * The orders to change so that what is at [from] goes to [to]. Only its own, and not those of its neighbours, unless
 * there is no room between them: two phones may have given the same order to two things.
 */
fun ordersToMove(orders: List<Double>, from: Int, to: Int): Map<Int, Double> {
    if (from == to || from !in orders.indices || to !in orders.indices) return emptyMap()
    val moved = orders.indices.toMutableList().apply { add(to, removeAt(from)) }
    val above = moved.getOrNull(to - 1)?.let { orders[it] }
    val below = moved.getOrNull(to + 1)?.let { orders[it] }
    val between = if (above == null) below!! - 1 else if (below == null) above + 1 else (above + below) / 2
    val fits = (above == null || above < between) && (below == null || between < below)
    if (fits) return mapOf(from to between)
    return moved.withIndex().associate { (at, i) -> i to at + 1.0 }.filter { (i, order) -> orders[i] != order }
}

/** What is on the same list of its screen as [one], in order. */
fun Snapshot.listWith(one: Entity): List<Entity> = when (one) {
    is Area -> areasIn(one.parent?.takeIf { it in areas })
    is Project -> projectsIn(one.place?.takeIf { it in areas })
    is Goal -> goalsIn(one.place?.takeIf { it in areas })
    is Action -> actionsAt(place(one.place)?.id).filter { it.isRoutine == one.isRoutine && (it.isRoutine || Agenda.isOpen(it, records)) }
    else -> emptyList()
}

/** What is in [area] or, if it is null, in none that still exists. */
fun Snapshot.areasIn(area: String?): List<Area> = areas.values.filter { it.parent?.takeIf(areas::containsKey) == area }.sortedBy { it.order }
fun Snapshot.projectsIn(area: String?): List<Project> = projects.values.filter { it.place?.takeIf(areas::containsKey) == area }.sortedBy { it.order }
fun Snapshot.goalsIn(area: String?): List<Goal> = goals.values.filter { it.place?.takeIf(areas::containsKey) == area }.sortedBy { it.order }

/** What changes in [list], which is in order, when what is at [from] goes to [to]. */
fun moved(list: List<Entity>, from: Int, to: Int): List<Entity> = ordersToMove(list.map(::orderOf), from, to).map { (i, order) ->
    when (val one = list[i]) {
        is Area -> one.copy(order = order)
        is Project -> one.copy(order = order)
        is Goal -> one.copy(order = order)
        is Action -> one.copy(order = order)
        else -> one
    }
}

private fun orderOf(one: Entity): Double = if (one is Action) one.order else (one as? Lasting)?.order ?: 0.0
