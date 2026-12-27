// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** What was done in one of the main areas, or in none of them. */
data class AreaShare(val area: Area?, val times: Int, val minutes: Int)

/** What was done of one importance. It is null for what was deleted without keeping it. */
data class LevelShare(val importance: Importance?, val times: Int, val minutes: Int)

/** What one action adds to an area or an importance. [action] is null if it was deleted, and then [name] may be empty. */
data class ActionShare(val action: Action?, val name: String, val times: Int, val minutes: Int?)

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

    /** By importance, as each action has it now, the most important first. Those without anything are left out. */
    val levels: List<LevelShare> = done.groupBy(::importanceOf)
        .map { (level, records) -> LevelShare(level, records.size, records.sumOf { minutesOf(it) ?: 0 }) }
        .sortedWith(compareBy(nullsLast()) { it.importance })

    /** What was done in one of [areas], or in none of them if it is null: what took more time goes first. */
    fun actionsOf(area: String?): List<ActionShare> = shares { mainArea(it)?.id == area }

    /** The same with what was done of one of [levels]. */
    fun actionsAt(level: Importance?): List<ActionShare> = shares { importanceOf(it) == level }

    private fun shares(isIn: (Record) -> Boolean): List<ActionShare> = done.filter(isIn)
        // Of what was deleted without a name there is nothing to tell apart.
        .groupBy { r -> r.actionId.takeIf { it in now.actions || !now.kept[it]?.name.isNullOrEmpty() } }
        .map { (id, records) ->
            val action = now.actions[id]
            val minutes = records.mapNotNull(::minutesOf)
            ActionShare(action, action?.name ?: now.kept[id]?.name.orEmpty(), records.size, minutes.sum().takeIf { minutes.isNotEmpty() })
        }
        .sortedWith(compareBy({ -(it.minutes ?: 0) }, { -it.times }, { it.name }))

    /** Those with an occasion that has already ended. */
    val routines: List<RoutineShare> by lazy {
        now.actionsInPlace.filter { it.isRoutine }
            .map { RoutineShare(it, now.agenda.consistency(it, from, to, today)) }.filter { it.total > 0 }
            .sortedWith(compareBy({ it.action.importance }, { it.action.order }, { it.action.name }))
    }

    private fun minutesOf(record: Record): Int? = (now.actions[record.actionId] ?: return now.kept[record.actionId]?.minutes).minutes

    private fun importanceOf(record: Record): Importance? = (now.actions[record.actionId] ?: return now.kept[record.actionId]?.importance).importance

    private fun mainArea(record: Record): Area? {
        val action = now.actions[record.actionId]
        val place = if (action != null) action.place else now.kept[record.actionId]?.area
        return now.placesAbove(place).lastOrNull { it is Area } as Area?
    }
}

/** A period, or as much of it as is compared, from one day to another, both included. */
class Stretch(val start: LocalDate, val end: LocalDate, val stats: Stats, /** Its days within a rest of any kind. */ val restDays: Int) {
    /** What was done in it says little about how much is usually done. */
    val isMostlyRest: Boolean get() = restDays * 2 > start.daysUntil(end)
}

/** One main area in the period that is looked at, and in each of the ones before. */
data class AreaChange(val area: Area?, val times: Int, val minutes: Int, val before: List<Int>)

/**
 * The period that begins on [start] next to the ones just before it. While it has not ended, the others
 * count only until the same day, or it would always seem to have less. It says what changed, not whether that is good.
 */
class Comparison(private val now: Snapshot, val horizon: Horizon, start: LocalDate, private val today: LocalDate) {
    /** Whether the period goes on after today, so that only a part of each one is compared. */
    val isPartial: Boolean = today >= start && today < horizon.end(start)

    val shown: Stretch = stretchFrom(start)

    /** From the nearest one back, without those that ended before anything was done for the first time. */
    val before: List<Stretch> = run {
        val first = now.records.all.filter { it.type == RecordType.DONE }.minOfOrNull { it.day }
        generateSequence(horizon.previous(start)) { horizon.previous(it) }.take(BEFORE)
            .takeWhile { first != null && first <= lastDay(it) }.map(::stretchFrom).toList()
    }

    /** Those that say how much is usual. If the one that is looked at was mostly a rest, nothing is. */
    private val usual: List<Int> = if (shown.isMostlyRest) emptyList() else before.indices.filter { !before[it].isMostlyRest }

    /** Every area in which something was done in any of them, with what has more now first. */
    val areas: List<AreaChange> = (listOf(shown) + before).let { all ->
        val times = all.map { one -> one.stats.areas.associateBy { it.area?.id } }
        all.flatMap { it.stats.areas }.map { it.area }.distinctBy { it?.id }.map { area ->
            val here = times.first()[area?.id]
            AreaChange(area, here?.times ?: 0, here?.minutes ?: 0, times.drop(1).map { it[area?.id]?.times ?: 0 })
        }.sortedWith(compareBy({ -it.times }, { it.area == null }, { -it.before.sum() }, { it.area?.name }))
    }

    /** Above every one of the usual periods is 1 and below every one is -1. Null if there is nothing to compare with. */
    fun changeOf(one: AreaChange): Int? {
        val others = usual.map { one.before[it] }.ifEmpty { return null }
        return if (one.times > others.max()) 1 else if (one.times < others.min()) -1 else 0
    }

    /** Main areas under way in which nothing was done in any of the periods. */
    val untouched: List<Area> = now.areas.values
        .filter { now.placesAbove(it.id).size == 1 && it.statusAt(today) == Status.ACTIVE && areas.none { one -> one.area?.id == it.id } }
        .sortedWith(compareBy({ it.order }, { it.name }))

    /** The last day of a period that counts here. A shorter month counts whole when its last days are missing. */
    private fun lastDay(start: LocalDate): LocalDate = when {
        !isPartial -> horizon.end(start)
        horizon == Horizon.WEEK -> start.plusDays(today.dayOfWeek.ordinal)
        else -> LocalDate(start.year, if (horizon == Horizon.MONTH) start.month else today.month, 1).let { month ->
            minOf(month.plusDays(today.day - 1), endOf(Period.MONTH, month))
        }
    }

    private fun stretchFrom(start: LocalDate) = now.stretch(start, lastDay(start), today)

    private companion object { const val BEFORE = 3 }
}

/** What was done from [start] to [end], and how many of those days were a rest. */
fun Snapshot.stretch(start: LocalDate, end: LocalDate, today: LocalDate): Stretch {
    val rests = settings.rests
    val restDays = if (rests.isEmpty()) 0
    else generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.count { (rests.at(it) ?: Rest.NONE) != Rest.NONE }
    return Stretch(start, end, Stats(this, start, end, today), restDays)
}
