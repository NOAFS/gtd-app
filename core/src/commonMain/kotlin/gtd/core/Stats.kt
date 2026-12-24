// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate

/** What was done in one of the main areas, or in none of them. */
data class AreaShare(val area: Area?, val times: Int, val minutes: Int)

/** How a routine came out in a period. */
data class RoutineShare(val action: Action, val consistency: Consistency) {
    val total: Int get() = consistency.fulfilled + consistency.missed
}

/** What was done from one day to another, both included. Plain counts, without marks or streaks. */
class Stats(private val now: Snapshot, private val from: LocalDate, private val to: LocalDate, private val today: LocalDate) {
    /** The same thing twice on one day counts once, as in Today. */
    private val done: List<Record> = now.records.all
        .filter { it.type == RecordType.DONE && it.day in from..to }.distinctBy { it.actionId to it.day }.toList()

    val times: Int get() = done.size

    /** One-off actions that were finished. */
    val finished: Int = done.count { r -> now.actions[r.actionId]?.let { !it.isRoutine } ?: (now.kept[r.actionId]?.once == true) }

    /** According to the estimates, because the app does not time anything. */
    val minutes: Int = done.sumOf { minutesOf(it) ?: 0 }
    val withoutEstimate: Int = done.count { minutesOf(it) == null }

    /** By the area on top of everything, from more to less. */
    val areas: List<AreaShare> = done.groupBy(::mainArea)
        .map { (area, records) -> AreaShare(area, records.size, records.sumOf { minutesOf(it) ?: 0 }) }
        .sortedWith(compareBy({ it.area == null }, { -it.times }, { it.area?.name }))

    /** Those with an occasion that has already ended. */
    val routines: List<RoutineShare> by lazy {
        now.actionsInPlace.filter { it.isRoutine }
            .map { RoutineShare(it, now.agenda.consistency(it, from, to, today)) }.filter { it.total > 0 }
            .sortedWith(compareBy({ it.action.importance }, { it.action.order }, { it.action.name }))
    }

    private fun minutesOf(record: Record): Int? = (now.actions[record.actionId] ?: return now.kept[record.actionId]?.minutes).minutes

    private fun mainArea(record: Record): Area? {
        val action = now.actions[record.actionId]
        val place = if (action != null) action.place else now.kept[record.actionId]?.area
        return now.placesAbove(place).lastOrNull { it is Area } as Area?
    }
}
