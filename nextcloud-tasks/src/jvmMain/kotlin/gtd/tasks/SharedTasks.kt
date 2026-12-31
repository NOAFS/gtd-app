// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Capture
import gtd.core.Edition
import gtd.core.Importance
import gtd.core.NextTime
import gtd.core.Origin
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Status
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import java.time.Instant
import java.time.ZoneId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.toJavaLocalDate
import kotlinx.serialization.Serializable

/** What the person has chosen to share. */
@Serializable
data class Sharing(
    /** Areas whose tasks never leave the phone without encryption. */
    val privateAreas: Set<String> = emptySet(),
    val withNotes: Boolean = false,
    /** The next time of each routine. */
    val withRoutines: Boolean = false,
    /** Also what cannot be done yet: what waits, is paused or is left for later. */
    val withSetAside: Boolean = false,
)

/**
 * Shows the tasks in a list of Nextcloud, **without encryption**. It
 * is off unless the person turns it on, on one phone.
 *
 * The app rules: the list is rewritten to match it. Only two things come back: a task that is
 * ticked or unticked there, and what is added there, which goes to the inbox. Calls block.
 */
class SharedTasks(
    private val db: Database,
    private val account: () -> Account?,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val open: (Account) -> TaskList = { CalDavList(it) },
) {
    @Serializable
    private data class Published(val hash: String, val isDone: Boolean, /** Null for one-off actions. */ val time: Time? = null)

    /** One of the times that a routine has to be done. Each one is a task of its own there, so that a late tick is never for another. */
    @Serializable
    private data class Time(
        val action: String,
        val occasion: LocalDate,
        val number: Int,
        /** The last day of the occasion. */
        val end: LocalDate,
        val variant: String? = null,
    ) {
        val id get() = "$action-$occasion-$number"
    }

    private class Wanted(val task: VTodo, val time: Time? = null)

    @Serializable
    private data class State(
        val sharing: Sharing,
        /** The account for which the person accepted it. */
        val place: String,
        /** Whether the list has been in the server since then. */
        val isCreated: Boolean = false,
        /** By the id of the action, or of the [Time]. */
        val published: Map<String, Published> = emptyMap(),
        /** The list as it was after a pass that had nothing to write. */
        val tag: String? = null,
        /** Tasks from there that are already in the inbox, until they are gone from the list. */
        val taken: Set<String> = emptySet(),
        val problem: Problem? = null,
    )

    private val lock = Any()

    /** Whether the folder that synchronises is in a Nextcloud. */
    val isPossible: Boolean get() = account()?.let(CalDavList::isPossible) == true

    /** Null when it is off. */
    val sharing: Sharing? get() = load()?.sharing

    /** What was wrong the last time, or null if nothing. */
    val problem: Problem? get() = load()?.problem

    /** Turns it on, or changes what is shared. */
    fun share(sharing: Sharing, title: String): Problem? = synchronized(lock) {
        val place = placeOf(account() ?: return Problem.NotWebDav)
        val before = load()?.takeIf { it.place == place } ?: State(sharing, place)
        save(before.copy(sharing = sharing, isCreated = false, tag = null))
        update(title)
    }

    /** Turns it off and removes the list from the server. If that fails, it stays on. */
    fun stop(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val problem = trying { account()?.takeIf { placeOf(it) == state.place }?.let { open(it).deleteAll() } }
        if (problem == null) forget()
        problem
    }

    /** Turns it off, and leaves the list where it is. */
    fun forget() = synchronized(lock) { save(null) }

    /** Makes both sides agree. Does nothing if it is off. */
    fun update(title: String = Edition.name): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val server = account() ?: return null
        if (state.place != placeOf(server)) {
            // Nobody has accepted to send anything without encryption to this other server.
            forget()
            return null
        }
        val problem = trying { pass(open(server), title) }
        val after = load() ?: return problem
        if (after.problem != problem) save(after.copy(problem = problem))
        return problem
    }

    private fun pass(list: TaskList, title: String) {
        var state = load()!!
        val tag = list.tag()
        if (tag == null) {
            // Whoever deletes the list in Nextcloud does not want it there again.
            if (state.isCreated) return forget()
            list.create(title)
            state = state.copy(isCreated = true, published = emptyMap(), tag = null).also(::save)
        } else if (tag == state.tag && state.taken.isEmpty() && wanted(state).mapValues { hashOf(it.value.task) } == state.published.mapValues { it.value.hash }) {
            return
        }

        if (!state.isCreated) state = state.copy(isCreated = true).also(::save)
        val files = list.all().mapNotNull { file -> ICalendar.read(file.text, zone())?.let { file to it } }
        val (ours, others) = files.partition { (_, task) -> task.uid.endsWith(OURS) }
        state = takeTicks(state, ours.map { it.second })
        val isEverythingTaken = takeNew(list, state, others)
        state = load()!!

        val wanted = wanted(state)
        val there = ours.associate { (file, task) -> task.uid.removeSuffix(OURS) to (file to task) }
        var published = state.published
        var isChanged = !isEverythingTaken
        try {
            for ((id, one) in wanted) {
                val task = one.task
                val hash = hashOf(task)
                val now = there[id]
                if (now != null && hash == published[id]?.hash && isSame(now.second, task)) continue
                isChanged = true
                // If someone has just touched it, the next pass sees it.
                if (list.put(now?.first?.name ?: "$id.ics", ICalendar.write(task, Instant.now()), now?.first?.etag)) {
                    published = published + (id to Published(hash, task.isDone, one.time))
                }
            }
            for ((id, found) in there) if (id !in wanted) {
                isChanged = true
                found.first.etag?.let { list.delete(found.first.name, it) }
            }
        } finally {
            // If it is cut off, what was written is known, and a tick there will not go unnoticed.
            published = published.filterKeys { it in wanted }
            save(state.copy(published = published, tag = null))
        }
        if (!isChanged) save(state.copy(published = published, tag = tag))
    }

    /** Whether nobody has changed there what the app wrote. */
    private fun isSame(there: VTodo, wanted: VTodo) = there.name == wanted.name && there.isDone == wanted.isDone &&
        there.due == wanted.due && there.priority == wanted.priority && there.note.trim() == wanted.note.trim()

    /** What was ticked or unticked there since the last pass. */
    private fun takeTicks(state: State, ours: List<VTodo>): State {
        var published = state.published
        for (task in ours) {
            val id = task.uid.removeSuffix(OURS)
            val before = published[id] ?: continue
            if (before.isDone == task.isDone) continue
            if (before.time != null) takeTick(before.time, task) else db.write {
                val action = this.before.actions[id] ?: return@write
                val marks = this.before.records.of(id).filter { it.type == RecordType.DONE || it.type == RecordType.SKIPPED }
                if (action.isRoutine || marks.isEmpty() != task.isDone) return@write
                if (task.isDone) {
                    add(Record(Database.newId(), id, RecordType.DONE, dayOf(task, action), 0, measures = action.usualValues))
                } else {
                    add(Record(Database.newId(), id, RecordType.UNDONE, today(), 0, cancels = marks.mapTo(HashSet()) { it.id }))
                }
            }
            published = published + (id to before.copy(isDone = task.isDone))
        }
        return if (published == state.published) state else state.copy(published = published).also(::save)
    }

    /** Does the same here with one time of a routine. If it was cut off after that, the second time changes nothing. */
    private fun takeTick(time: Time, task: VTodo) = db.write {
        val action = before.actions[time.action]?.takeIf { it.isRoutine } ?: return@write
        val marks = before.records.of(action.id).filter { it.occasion == time.occasion }
        val days = daysOf(time)
        if (task.isDone) {
            // If another one has already begun, this one was for its day, as when the person says it later in the app.
            val isOver = before.agenda.nextTime(action, today())?.occasion?.start != time.occasion
            val day = dayOf(task, action).let { if (isOver) minOf(it, time.end) else it }
            if (days.size >= time.number || day in days || marks.any { it.type == RecordType.SKIPPED }) return@write
            add(Record(Database.newId(), action.id, RecordType.DONE, day, 0, time.occasion, variant = time.variant, measures = action.usualValues))
        } else {
            val day = days.getOrNull(time.number - 1) ?: return@write
            val cancelled = marks.filter { it.type == RecordType.DONE && it.day == day }.mapTo(HashSet()) { it.id }
            add(Record(Database.newId(), action.id, RecordType.UNDONE, today(), 0, cancels = cancelled))
        }
    }

    /** The days on which its occasion was done, in order. */
    private fun daysOf(time: Time): List<LocalDate> = db.snapshot.records.doneDays(time.action)[time.occasion].orEmpty().sorted()

    /** The day on which it was ticked there. */
    private fun dayOf(task: VTodo, action: Action): LocalDate =
        task.completed?.let { db.dayOf(it, zone()) }?.coerceIn(minOf(action.created, today()), today()) ?: today()

    /** Moves to the inbox what was added there. Returns whether nothing is left for another pass. */
    private fun takeNew(list: TaskList, state: State, others: List<Pair<TaskList.File, VTodo>>): Boolean {
        val open = others.filter { (_, task) -> !task.isDone && !task.repeats && task.name.isNotBlank() }
        val now = Instant.now()
        // Whoever has just created it may still be writing.
        val ready = open.filter { (_, task) -> task.changed.let { it == null || it > now || it < now.minusSeconds(QUIET_SECONDS) } }
            .take(MAX_NEW)
        val new = ready.filter { (_, task) -> captureId(task) !in state.taken }
        if (new.isNotEmpty()) {
            db.write { for ((_, task) in new) put(Capture(captureId(task), textOf(task), today(), Origin.IMPORTED, db.now())) }
        }
        // First it is safe in the phone, then that is noted, and only then it goes from the server.
        var taken = state.taken + new.map { captureId(it.second) }
        save(state.copy(taken = taken))
        for ((file, task) in ready) {
            if (file.etag != null && list.delete(file.name, file.etag)) taken = taken - captureId(task)
        }
        taken = taken.intersect(others.mapTo(HashSet()) { captureId(it.second) })
        save(state.copy(taken = taken))
        return ready.size == open.size && taken.isEmpty()
    }

    private fun textOf(task: VTodo) =
        listOf(task.name, task.due?.toString().orEmpty(), task.note).filter { it.isNotBlank() }.joinToString("\n") { it.trim() }.take(MAX_TEXT)

    private fun captureId(task: VTodo) = "nc" + digest(task.uid)

    /** What has to be in the list, by the id that it has there. */
    private fun wanted(state: State): Map<String, Wanted> {
        val data = db.snapshot
        val today = today()
        val open = if (state.sharing.withSetAside) {
            data.actionsInPlace.filter { !it.isRoutine && it.statusAt(today) != Status.CLOSED && Agenda.isOpen(it, data.records) }
        } else {
            data.agenda.today(today).pending.filter { it.occasion == null }.map { it.action } + data.agenda.next(today)
        }
        // What was in the list stays a week ticked, instead of vanishing.
        val since = today.minus(DONE_DAYS, DateTimeUnit.DAY)
        val done = data.actionsInPlace.filter { action ->
            action.id in state.published && !action.isRoutine && !Agenda.isOpen(action, data.records) &&
                data.records.of(action.id).any { it.type == RecordType.DONE && it.day >= since }
        }
        // Deleting an area leaves its actions loose, and they are as private as before.
        fun isShared(action: Action) = data.idsAbove(action.place).none { it in state.sharing.privateAreas }
        val oneOff = (open + done).distinctBy { it.id }.filter(::isShared).associate { it.id to Wanted(taskOf(it, state.sharing)) }
        if (!state.sharing.withRoutines) return oneOff
        val routines = data.actionsInPlace.filter { it.isRoutine && isShared(it) }.associateBy { it.id }
        val times = routines.values.mapNotNull { action ->
            data.agenda.nextTime(action, today)?.let { timeOf(action, it, state.sharing) }
        }
        // What was done today stays ticked until tomorrow, so that it can be taken back there.
        val doneTimes = state.published.values.mapNotNull { it.time }.mapNotNull { time ->
            val day = daysOf(time).getOrNull(time.number - 1)?.takeIf { it >= today } ?: return@mapNotNull null
            val action = routines[time.action] ?: return@mapNotNull null
            time to taskOf(action, state.sharing).copy(uid = time.id + OURS, name = nameOf(action, time.variant), isDone = true, completed = noonOf(day))
        }
        return oneOff + (times + doneTimes).associate { (time, task) -> time.id to Wanted(task, time) }
    }

    private fun timeOf(action: Action, next: NextTime, sharing: Sharing): Pair<Time, VTodo> {
        val time = Time(action.id, next.occasion.start, next.number, next.occasion.end, next.variant)
        return time to taskOf(action, sharing).copy(
            uid = time.id + OURS, name = nameOf(action, next.variant), due = next.day.toJavaLocalDate(), isDone = false, completed = null,
        )
    }

    private fun nameOf(action: Action, variant: String?) = if (variant == null) action.name else "${action.name} · $variant"

    private fun noonOf(day: LocalDate): Instant = day.toJavaLocalDate().atTime(12, 0).atZone(zone()).toInstant()

    private fun taskOf(action: Action, sharing: Sharing): VTodo {
        val data = db.snapshot
        val done = data.records.of(action.id).lastOrNull { it.type == RecordType.DONE }
        return VTodo(
            uid = action.id + OURS,
            name = action.name,
            note = if (sharing.withNotes) action.note else "",
            due = action.due?.toJavaLocalDate(),
            priority = when (action.importance) {
                Importance.ESSENTIAL -> 1
                Importance.IMPORTANT -> 5
                Importance.IMPROVEMENT -> 9
            },
            categories = listOfNotNull(data.place(action.place)?.name),
            isDone = done != null,
            completed = done?.day?.let(::noonOf),
        )
    }

    private fun today(): LocalDate = db.today(zone())

    private fun hashOf(task: VTodo) = digest(task.toString())

    private fun load(): State? = db.remembered(KEY)

    private fun save(state: State?) = db.remember(KEY, state)

    private companion object {
        const val KEY = "nextcloudTasks"
        const val OURS = "@urdimbre"
        const val DONE_DAYS = 7
        const val QUIET_SECONDS = 120L
        const val MAX_NEW = 200
        const val MAX_TEXT = 10_000
    }
}
