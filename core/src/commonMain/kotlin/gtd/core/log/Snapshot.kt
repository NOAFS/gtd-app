// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.log

import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Capture
import gtd.core.DAYS_EARLY
import gtd.core.DayChoice
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Kept
import gtd.core.Importance
import gtd.core.Place
import gtd.core.Plan
import gtd.core.Prize
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.Purchase
import gtd.core.RecordBook
import gtd.core.Rest
import gtd.core.Settings
import gtd.core.Status
import gtd.core.Tag
import gtd.core.Timeline
import gtd.core.at

/** Everything there is at one moment. It never changes: each write gives a new one. */
class Snapshot(
    private val entities: Map<String, Map<String, Entity>> = emptyMap(),
    val records: RecordBook = RecordBook.EMPTY,
    /** Where the areas and projects that were deleted used to be, by their id. */
    private val placesOfDeleted: Map<String, String> = emptyMap(),
    /** One with the same entities, which may already have worked out what depends only on them. */
    sameEntities: Snapshot? = null,
) {
    val actions: Map<String, Action> get() = all(Kinds.ACTION)
    val projects: Map<String, Project> get() = all(Kinds.PROJECT)
    val areas: Map<String, Area> get() = all(Kinds.AREA)
    val tags: Map<String, Tag> get() = all(Kinds.TAG)
    val captures: Map<String, Capture> get() = all(Kinds.CAPTURE)
    val days: Map<String, DayChoice> get() = all(Kinds.DAY)
    val plans: Map<String, Plan> get() = all(Kinds.PLAN)
    val goals: Map<String, Goal> get() = all(Kinds.GOAL)
    val attributes: Map<String, Attribute> get() = all(Kinds.ATTRIBUTE)
    val prizes: Map<String, Prize> get() = all(Kinds.PRIZE)
    val purchases: Map<String, Purchase> get() = all(Kinds.PURCHASE)
    val kept: Map<String, Kept> get() = all(Kinds.KEPT)
    val proposals: Map<String, Proposal> get() = all(Kinds.PROPOSAL)
    val settings: Settings get() = all(Kinds.SETTINGS)[Settings.ID] ?: Settings()

    /** Actions as their project and areas leave them: what is paused above pauses them too, and so does a rest. */
    val actionsInPlace: List<Action> get() = placing.value.actions

    /** [withoutRests] has only those that a rest pauses at some time, by their id. */
    private class Placed(val actions: List<Action>, val withoutRests: Map<String, Action>)

    private val placing: Lazy<Placed> = sameEntities?.placing ?: lazy(::placeActions)

    private fun placeActions(): Placed {
        // Many actions share a few places, and a few ways of resting.
        val above = HashMap<String?, List<Place>>()
        val rests = HashMap<Pair<Boolean, Set<String>>, Timeline<Status>>()
        val pausable = settings.restPauses.values.flatMapTo(HashSet()) { it }
        val withoutRests = HashMap<String, Action>()
        val placed = actions.values.map { action ->
            val places = above.getOrPut(action.place) { placesAbove(action.place) }
            val isIn = if (pausable.isEmpty()) emptySet()
            else (places.map { it.id } + action.tags.filterValues { it }.keys).filterTo(HashSet()) { it in pausable }
            val isEssential = action.importance == Importance.ESSENTIAL
            val rest = rests.getOrPut(isEssential to isIn) { restOf(isEssential, isIn) }
            fun with(status: Timeline<Status>) = if (status === action.status) action else action.copy(status = status)
            val free = with(inherited(action.status, places.map { it.status }))
            if (Status.PAUSED !in rest.values) return@map free
            withoutRests[action.id] = free
            with(inherited(action.status, places.map { it.status } + listOf(rest)))
        }
        return Placed(placed, withoutRests)
    }

    /** When the rests pause something that [isIn] those areas and tags. */
    private fun restOf(isEssential: Boolean, isIn: Set<String>): Timeline<Status> {
        val (rests, pauses) = settings.rests to settings.restPauses
        return (rests.keys + pauses.keys).associateWith { day ->
            val isPaused = when (rests.at(day) ?: Rest.NONE) {
                Rest.NONE -> false
                Rest.EVERYTHING -> true
                Rest.ONLY_ESSENTIAL -> !isEssential || pauses.at(day).orEmpty().any { it in isIn }
                Rest.CHOSEN -> pauses.at(day).orEmpty().any { it in isIn }
            }
            if (isPaused) Status.PAUSED else Status.ACTIVE
        }
    }

    val agenda: Agenda by lazy {
        val held = projects.values.filter { it.ordered }.flatMapTo(HashSet()) { project ->
            actionsInPlace.filter { it.place == project.id && !it.isRoutine && Agenda.isOpen(it, records) }
                .sortedWith(compareBy({ it.order }, { it.created }, { it.id })).drop(1).map { it.id }
        }
        Agenda(actionsInPlace, records, days, held, placing.value.withoutRests, daysBefore = if (settings.risesEarly) DAYS_EARLY else 0)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Entity> all(kind: Kind<T>): Map<String, T> = entities[kind.name].orEmpty() as Map<String, T>

    /** What helps a goal: what says so, and the actions of a project that does. */
    fun helps(action: Action, goal: String): Boolean =
        goal in action.goals || projects[action.place]?.goals?.containsKey(goal) == true

    /** A place that still exists. What lived in something deleted is loose, not lost. */
    fun place(id: String?): Place? = id?.let { projects[it] ?: areas[it] }

    /** From the nearest place outwards. */
    fun placesAbove(id: String?): List<Place> {
        val found = ArrayList<Place>()
        var next = place(id)
        // Two phones can put two areas inside each other, so stop at the first repeated one.
        while (next != null && found.none { it.id == next.id }) {
            found += next
            next = when (next) {
                is Project -> place(next.place)
                is Area -> place(next.parent)
                else -> null
            }
        }
        return found
    }

    /** Like [placesAbove], but by their ids, and going also through those that were deleted: what was private inside stays so. */
    fun idsAbove(id: String?): Set<String> {
        val found = LinkedHashSet<String>()
        var next = id
        while (next != null && found.add(next)) {
            next = when (val place = place(next)) {
                is Project -> place.place
                is Area -> place.parent
                else -> placesOfDeleted[next]
            }
        }
        return found
    }

    private fun inherited(own: Timeline<Status>, from: List<Timeline<Status>>): Timeline<Status> {
        val above = from.filter { it.isNotEmpty() }
        if (above.isEmpty()) return own
        val lines = listOf(own) + above
        return lines.flatMapTo(HashSet()) { it.keys }.associateWith { day ->
            lines.firstNotNullOfOrNull { line -> line.at(day)?.takeIf { it != Status.ACTIVE } } ?: Status.ACTIVE
        }
    }

    /**
     * With these entities, by kind and id, in place of the ones there were. Null takes one away, and
     * [deleted] says where it was.
     */
    fun with(new: Map<Pair<String, String>, Entity?>, deleted: Map<String, String> = emptyMap()): Snapshot {
        if (new.isEmpty()) return this
        val next = HashMap(entities)
        for ((kind, changes) in new.entries.groupBy { it.key.first }) {
            val ofKind = LinkedHashMap(entities[kind].orEmpty())
            for ((key, entity) in changes) if (entity == null) ofKind -= key.second else ofKind[key.second] = entity
            next[kind] = ofKind
        }
        return Snapshot(next, records, placesOfDeleted - new.keys.mapTo(HashSet()) { it.second } + deleted)
    }

    fun with(new: Collection<gtd.core.Record>) =
        if (new.isEmpty()) this else Snapshot(entities, records + new, placesOfDeleted, sameEntities = this)
}
