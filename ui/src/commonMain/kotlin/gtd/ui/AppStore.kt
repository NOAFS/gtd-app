// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Avoided
import gtd.core.Cadence
import gtd.core.DayChoice
import gtd.core.Done
import gtd.core.Entity
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Period
import gtd.core.Place
import gtd.core.Project
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Review
import gtd.core.Rewards
import gtd.core.Status
import gtd.core.Step
import gtd.core.Tag
import gtd.core.Timeline
import gtd.core.Unmarked
import gtd.core.at
import gtd.core.effectiveDay
import gtd.core.inside
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import gtd.core.occasions
import gtd.core.orderAfter
import gtd.core.routineFor
import gtd.core.startOf
import gtd.data.DAYS_IN_TRASH
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Puts back what was just done. */
typealias Undo = () -> Unit

/** What stays of an action that is erased for good. */
enum class Trace { NOTHING, NO_NAME, NAME }

/** What the screens read and do. Every action is saved at once and returns how to undo it. */
class AppStore(db: Database, private val now: () -> LocalDateTime) : PhoneSettings(db) {
    var data by mutableStateOf(db.snapshot)
        private set

    var today by mutableStateOf(currentDay())
        private set

    /** The day on screen: today, or an earlier one to correct it. */
    var shownDay by mutableStateOf(today)
        private set

    /** The person can use the app before choosing how to start, so this is only a hint. */
    var hasStarted by mutableStateOf(db.local(STARTED) != null || !isEmpty(data))
        private set

    val review: Review get() = Review(data, today)

    init {
        db.listen { data = db.snapshot }
    }

    internal fun write(block: Database.Edit.() -> Unit): Boolean = trying { db.write(block) }

    private fun currentDay() = effectiveDay(now(), db.snapshot.settings.changeHour)

    private fun isEmpty(data: Snapshot) = Kinds.all.all { data.all(it).isEmpty() }

    fun finishStart() {
        setLocal(STARTED, "yes")
        hasStarted = true
    }

    /** Called when the app comes back and every minute, so that the day changes with it open. */
    fun refreshDay() {
        val day = currentDay()
        if (day == today) return
        if (shownDay == today) shownDay = day
        today = day
    }

    fun show(day: LocalDate) {
        if (day <= today) shownDay = day
    }

    // Doing

    fun complete(
        pending: Pending,
        variant: String? = pending.variant,
        quantity: Double? = pending.action.quantity,
        day: LocalDate = shownDay,
        measures: Map<String, Int> = emptyMap(),
        note: String = "",
    ): Undo {
        val record = record(pending.action, RecordType.DONE, pending.occasion?.start, day, variant, quantity = quantity)
            .copy(measures = measures, note = note)
        val action = data.actions[pending.action.id]
        if (action != null && !action.isRoutine && choice(day).task == action.id) return markDay(day, record)
        // Those ticked for another occasion stay: marking yesterday must not take away what was begun today.
        fun isOver(step: Step) = step.done && (step.occasion == null || step.occasion == pending.occasion?.start)
        if (action == null || !action.isRoutine || action.steps.values.none(::isOver)) return add(record)
        // The steps of something that repeats start again the next time.
        val restarted = action.copy(steps = action.steps.mapValues { (_, step) -> if (isOver(step)) step.copy(done = false) else step })
        write {
            put(restarted)
            add(record)
        }
        return {
            undo(action, setOf(record.id), record)
            write { put(action, from = restarted) }
        }
    }

    /** Does a review of something that had been forgotten: the waits begin again from the shortest one. */
    fun startReviewsAgain(pending: Pending, measures: Map<String, Int> = emptyMap(), note: String = ""): Undo {
        val day = shownDay
        val takeBack = complete(pending, day = day, measures = measures, note = note)
        val action = data.actions[pending.action.id] ?: return takeBack
        val rule = action.routineFor(day) ?: return takeBack
        val cadence = rule.cadence as? Cadence.AfterLast ?: return takeBack
        val again = rule.copy(cadence = cadence.copy(first = day))
        val restore = save(action.copy(routine = action.routine.filterKeys { it < day } + (day to again)))
        return {
            restore()
            takeBack()
        }
    }

    /** Changes what was noted when [done] was. Records never change, so another one takes its place. */
    fun note(done: Done, measures: Map<String, Int>, note: String) {
        val old = data.records.of(done.action.id).lastOrNull { it.id in done.records } ?: return
        if (old.measures == measures && old.note == note) return
        val new = old.copy(id = Database.newId(), measures = measures, note = note)
        val day = choice(old.day)
        write {
            add(cancelling(old.actionId, done.records, old.day))
            add(new)
            if (day.mark == old.id) put(day.copy(mark = new.id), from = day)
        }
    }

    /** What the routine of the task of the day needs to be done on [day], if there is one and it is its turn. */
    private fun routineMark(day: LocalDate): Record? {
        val routine = data.settings.taskRoutine?.ifEmpty { null } ?: return null
        val pending = data.agenda.today(day).toDo(routine) ?: return null
        return record(pending.action, RecordType.DONE, pending.occasion?.start, day, pending.variant, quantity = pending.action.quantity)
    }

    /** Adds [record], if any, and does the routine of the task of the day with it. */
    private fun markDay(day: LocalDate, record: Record?, change: DayChoice.() -> DayChoice = { this }): Undo {
        val before = data.days[day.toString()]
        val mark = routineMark(day)
        val after = choice(day).change().let { if (mark == null) it else it.copy(mark = mark.id) }
        write {
            record?.let(::add)
            mark?.let(::add)
            if (after != before) put(after)
        }
        return {
            write {
                listOfNotNull(record, mark).forEach { add(cancelling(it.actionId, setOf(it.id), day)) }
                if (after != before) if (before == null) delete(after) else put(before, from = after)
            }
        }
    }

    /**
     * Some progress was made in the task of the day. It stays open for another day, but it asks for
     * nothing more today, and the routine of working on it is done.
     */
    fun advance(action: Action): Undo = markDay(shownDay, null) { copy(advanced = advanced + (action.id to true)) }

    fun takeBackAdvance(action: Action, day: LocalDate = shownDay) = takeBackMark(day) { copy(advanced = advanced - action.id) }

    /** Adds [records] that cancel others. What the routine was done for no longer counts, so neither does the routine. */
    private fun takeBackMark(day: LocalDate, records: List<Record> = emptyList(), change: DayChoice.() -> DayChoice = { this }) {
        val before = choice(day)
        val changed = before.change()
        val mark = changed.mark?.takeIf { changed.advanced.isEmpty() }
        val marked = data.records.all.firstOrNull { it.id == mark }
        val after = if (mark == null) changed else changed.copy(mark = null)
        write {
            records.forEach(::add)
            if (marked != null) add(cancelling(marked.actionId, setOf(marked.id), day))
            if (after != before) put(after, from = before)
        }
    }

    /** Ticks a step. The last one completes the action, if it is its turn. */
    fun toggleStep(action: Action, step: String) {
        val agenda = data.agenda
        val before = agenda.withStepsOn(shownDay, action)
        val now = before.steps[step] ?: return
        val new = before.copy(steps = before.steps + (step to now.copy(done = !now.done, occasion = agenda.occasionOn(shownDay, action))))
        save(new)
        if (new.steps.values.any { !it.done }) return
        val pending = if (action.isRoutine) data.agenda.today(shownDay).toDo(action.id)
        else Pending(new, null).takeIf { Agenda.isOpen(new, data.records) }
        pending?.let(::complete)
    }

    fun skip(pending: Pending) = add(record(pending.action, RecordType.SKIPPED, pending.occasion?.start))

    /** The records that leave out the present occasion of a routine. */
    fun skipsNow(action: Action): Set<String> {
        val open = action.occasions(today.minus(MONTH_DAYS, DateTimeUnit.DAY), today).filter { today in it }.map { it.start }
        return data.records.of(action.id).filter { it.type == RecordType.SKIPPED && (it.day == today || it.occasion in open) }.mapTo(HashSet()) { it.id }
    }

    /** What was left out is asked for again. */
    fun takeBackSkips(action: Action) = undo(action, skipsNow(action))

    fun postpone(pending: Pending, to: LocalDate) =
        add(record(pending.action, RecordType.POSTPONED, pending.occasion?.start, postponedTo = to))

    fun happened(avoided: Avoided) = add(record(avoided.action, RecordType.HAPPENED, shownDay))

    /** Takes back the last time that something to avoid was noted that day. */
    fun takeBack(avoided: Avoided) = undo(avoided.action, setOfNotNull(avoided.records.lastOrNull()))

    fun undo(done: Done, day: LocalDate = shownDay) {
        if (!done.action.isRoutine && choice(day).task == done.action.id) takeBackMark(day, listOf(cancelling(done.action.id, done.records, day)))
        else undo(done.action, done.records)
    }

    /** Takes back that a one-off action was done, whenever that was. */
    fun reopen(action: Action) {
        for ((day, marks) in data.records.of(action.id).filter { it.type == RecordType.DONE || it.type == RecordType.SKIPPED }.groupBy { it.day }) {
            undo(action, marks.mapTo(HashSet()) { it.id }, marks.first().copy(day = day))
        }
    }

    private fun add(record: Record): Undo {
        write { add(record) }
        return { undo(data.actions[record.actionId], setOf(record.id), record) }
    }

    private fun undo(action: Action?, records: Set<String>, like: Record? = null) {
        val id = action?.id ?: like?.actionId ?: return
        write { add(cancelling(id, records, like?.day ?: shownDay)) }
    }

    internal fun cancelling(actionId: String, records: Set<String>, day: LocalDate) =
        Record(Database.newId(), actionId, RecordType.UNDONE, day, 0, cancels = records)

    internal fun record(
        action: Action,
        type: RecordType,
        occasion: LocalDate?,
        day: LocalDate = shownDay,
        variant: String? = null,
        postponedTo: LocalDate? = null,
        quantity: Double? = null,
    ) = Record(Database.newId(), action.id, type, day, 0, occasion, postponedTo, variant, quantity)

    // Asking about the days before

    /** Kept also here, so that if it cannot be saved it is not asked again and again. */
    private var askedHere: LocalDate? = null

    private val yesterday: LocalDate get() = today.minus(1, DateTimeUnit.DAY)

    /** The first of the days not asked about yet. After a long time away, only the last few matter. */
    internal fun askFrom(): LocalDate = listOfNotNull(data.settings.askedUntil, askedHere).maxOrNull()?.plus(1, DateTimeUnit.DAY)
        .let { maxOf(it ?: yesterday, today.minus(DAYS_ASKED, DateTimeUnit.DAY)) }

    internal fun unmarkedSince(from: LocalDate): List<Unmarked> = data.agenda.unmarked(from, yesterday)

    fun hasToAsk(): Boolean = data.settings.asksUnmarked && askFrom().let { it <= yesterday && unmarkedSince(it).isNotEmpty() }

    /** What was not marked stays as it was, and is not asked about any more. */
    internal fun finishAsking() {
        askedHere = yesterday
        save(data.settings.copy(askedUntil = yesterday))
    }

    /** It begins with today, which will be asked about tomorrow. */
    fun askUnmarked(on: Boolean) = save(data.settings.copy(asksUnmarked = on, askedUntil = if (on) yesterday else data.settings.askedUntil))

    // Changing

    /** Saves new versions of things, or new things. */
    fun save(vararg entities: Entity): Undo {
        val before = entities.map { it to current(it) }
        write { entities.forEach(::put) }
        return { write { for ((new, old) in before) if (old == null) delete(new) else put(old, from = new) } }
    }

    /** Gives a one-off action other dates. They replace the day to which it had been postponed. */
    fun reschedule(action: Action, due: LocalDate? = action.due, visibleFrom: LocalDate? = action.visibleFrom) {
        val postponed = data.records.of(action.id).filter { it.type == RecordType.POSTPONED }.mapTo(HashSet()) { it.id }
        write {
            put(action.copy(due = due, visibleFrom = visibleFrom))
            if (postponed.isNotEmpty()) add(cancelling(action.id, postponed, today))
        }
    }

    fun delete(vararg entities: Entity): Undo {
        val rewards = Rewards(data, today)
        val kept = entities.filterIsInstance<Action>().mapNotNull(rewards::toKeep)
        write {
            entities.forEach(::delete)
            kept.forEach(::put)
        }
        return { save(*entities) }
    }

    /** The areas where something new can go. */
    val openAreas: List<Area> get() = data.areas.values.filter { it.statusAt(today) != Status.CLOSED }

    /** Puts [actions] in [place], after what there is and in the order given. [created] is the place, if it is new. */
    fun move(actions: List<Action>, place: String?, created: Area? = null): Undo {
        val first = nextOrder(place)
        val gains = gainsIn(place)
        val moved = actions.mapIndexed { i, a -> 
            a.copy(place = place, order = first + i, gains = a.gains.ifEmpty { gains }, inInbox = a.inInbox && place == null)
        }
        return save(*(listOfNotNull(created) + moved).toTypedArray())
    }

    /** What is still to be done in a project, also what is paused or waiting. */
    fun openIn(project: Project): List<Action> = data.actions.values.filter {
        it.place == project.id && it.statusAt(today) != Status.CLOSED && (it.isRoutine || Agenda.isOpen(it, data.records))
    }

    /** Deletes an area with everything in it, at any depth. */
    fun deleteWithAll(area: Area): Undo = delete(area, *data.inside(area.id).map { it.entity }.toTypedArray())

    /** Deletes an area and puts what was in it in [to], also what was done, after what there is there. */
    fun deleteMoving(area: Area, to: String): Undo {
        val first = nextOrder(to)
        val before = data.inside(area.id).filter { it.depth == 0 }.map { it.entity }
        val after = before.filterIsInstance<Action>().mapIndexed { i, a -> a.copy(place = to, order = first + i) } +
            before.filterIsInstance<Goal>().map { it.copy(place = to) } +
            before.filterIsInstance<Project>().map { it.copy(place = to) } +
            before.filterIsInstance<Area>().map { it.copy(parent = to) }
        write {
            delete(area)
            after.forEach(::put)
        }
        return { save(area, *before.toTypedArray()) }
    }

    /** What went to the trash and was inside [place], at any depth. */
    fun deletedInside(place: Entity, deleted: List<Entity>): List<Entity> {
        val found = LinkedHashSet<Entity>()
        fun add(id: String) {
            for (one in deleted) if (placeOf(one) == id && one.id != place.id && found.add(one)) add(one.id)
        }
        if (place is Place) add(place.id)
        return found.toList()
    }

    private fun placeOf(entity: Entity): String? = when (entity) {
        is Action -> entity.place
        is Project -> entity.place
        is Goal -> entity.place
        is Area -> entity.parent
        else -> null
    }

    /** Deletes a project with what is in it. What was in an area stays, without a place. */
    fun deletePlace(place: Entity): Undo {
        val inside = if (place is Project) data.actions.values.filter { it.place == place.id } else emptyList()
        return delete(place, *inside.toTypedArray())
    }

    /** Deletes only the project. Everything in it, also what was done, goes to where the project was. */
    fun deleteKeepingActions(project: Project): Undo {
        val inside = data.actions.values.filter { it.place == project.id }.sortedBy { it.order }
        val to = data.place(project.place)?.id
        val first = nextOrder(to)
        write {
            delete(project)
            inside.forEachIndexed { i, action -> put(action.copy(place = to, order = first + i)) }
        }
        return { save(project, *inside.toTypedArray()) }
    }

    private fun <T : Entity> current(entity: T): T? = data.all(Kinds.of(entity))[entity.id]

    fun recentlyDeleted(): List<Entity> = db.deletedInLastDays(DAYS_IN_TRASH)

    /** For good: nothing can bring back [entities], which had already been deleted. */
    fun erase(entities: List<Entity>, trace: Trace = Trace.NO_NAME): Boolean {
        val actions = entities.filterIsInstance<Action>()
        val isDone = write {
            entities.forEach(::erase)
            for (action in actions) data.kept[action.id]?.let { kept ->
                put(if (trace == Trace.NAME) kept.copy(name = action.name, named = true) else kept.copy(name = "", named = false))
            }
        }
        // Afterwards, because what is replaced is written over at once, and what is only deleted waits.
        if (!isDone || trace != Trace.NOTHING) return isDone
        return write {
            for (action in actions) {
                data.kept[action.id]?.let(::delete)
                val marks = data.records.of(action.id).mapTo(HashSet()) { it.id }
                if (marks.isNotEmpty()) add(cancelling(action.id, marks, today))
            }
        }
    }

    /** Whether erasing [entity] leaves anything to choose about: it was done some time. */
    fun hasTrace(entity: Entity): Boolean = entity is Action && (entity.id in data.kept || data.records.of(entity.id).isNotEmpty())

    fun setStatus(entity: Entity, status: Status, waitingFor: String = ""): Undo {
        val change = mapOf(today to status)
        return save(
            when (entity) {
                is Action -> entity.copy(status = entity.status + change, waitingFor = waitingFor)
                is Project -> entity.copy(status = entity.status + change)
                is Area -> entity.copy(status = entity.status + change)
                is Goal -> entity.copy(status = entity.status + change)
                else -> error("It has no status")
            },
        )
    }

    fun newAction(name: String, place: String? = null) =
        Action(Database.newId(), name.trim(), today, place = place, order = nextOrder(place), gains = gainsIn(place))

    fun newArea(name: String, parent: String? = null) =
        Area(Database.newId(), name, parent = parent, order = data.areas.values.orderAfter { it.order })

    /** What the nearest area that says something proposes. */
    fun gainsIn(place: String?): Timeline<Gain> =
        data.placesAbove(place).firstNotNullOfOrNull { (it as? Area)?.gain }?.takeIf { !it.isEmpty }?.let { mapOf(today to it) }.orEmpty()

    /**
     * The open actions for which [area] is the one that proposes, by whether they still have what it
     * proposed [before] or nothing at all, or somebody gave them something else.
     */
    fun askedByGain(area: String, before: Gain): Pair<List<Action>, List<Action>> = data.actions.values
        .filter { it.statusAt(today) != Status.CLOSED && (it.isRoutine || Agenda.isOpen(it, data.records)) }
        .filter { a -> data.placesAbove(a.place).firstOrNull { (it as? Area)?.gain != null }?.id == area }
        .partition { a -> a.gains.at(today)?.isLike(before) ?: true }

    /** From today on [actions] give [gain]. What was already earned stays as it was. */
    fun give(gain: Gain, actions: List<Action>): Undo =
        save(*actions.filterNot { (it.gains.at(today) ?: Gain()).isLike(gain) }.map { it.copy(gains = it.gains + (today to gain)) }.toTypedArray())

    /** What doing [pending] on [day] is going to give, in few words. Empty if nothing, or if that is not in use. */
    fun gainOf(pending: Pending, day: LocalDate): String {
        val gain = pending.action.gains.at(day) ?: return ""
        // The same occasion counts once a day.
        val occasion = pending.occasion?.start
        if (data.records.of(pending.action.id).any { it.type == RecordType.DONE && it.day == day && it.occasion == occasion }) return ""
        val settings = data.settings
        val attributes = if (settings.attributes) data.attributes.values.sortedBy { it.order } else emptyList()
        val parts = attributes.mapNotNull { one -> gain.attributes[one.id]?.takeIf { it > 0 }?.let { "+$it ${one.name}" } } +
            listOfNotNull(gain.coins.takeIf { settings.coins && it > 0 }?.let { "+" + coins(it) })
        return parts.joinToString()
    }

    fun nextOrder(place: String?) = data.actions.values.filter { it.place == place }.orderAfter { it.order }

    private fun choice(day: LocalDate) = data.days[day.toString()] ?: DayChoice(day.toString())

    fun chooseTaskOfTheDay(action: Action?): Undo = save(choice(shownDay).copy(task = action?.id))

    val isMinimumDay: Boolean get() = choice(shownDay).minimum

    fun setMinimumDay(on: Boolean): Undo = save(choice(shownDay).copy(minimum = on))

    /** Finds a tag by its name, whatever its capitals, or creates it. */
    fun tag(name: String): Tag {
        val clean = name.trim().trimStart('#', '@')
        return data.tags.values.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: Tag(Database.newId(), clean).also { save(it) }
    }

    /** For a week whose review day will not do. */
    fun bringReviewForward() {
        save(plan(startOf(Period.WEEK, today)).copy(early = true))
    }

    /** As the person calls it. */
    fun nameOf(importance: Importance): String = data.settings.importanceNames[importance.name]?.ifBlank { null } ?: usualName(importance)

    /** At what time [done] was marked. Null if that was on another day, to correct [day]. */
    internal fun markedAt(done: Done, day: LocalDate): LocalTime? =
        Instant.fromEpochMilliseconds(done.sequence).toLocalDateTime(TimeZone.currentSystemDefault())
            .takeIf { effectiveDay(it, data.settings.changeHour) == day }?.time

    /** What the clock says, for what does not go by whole days. */
    val time: LocalDateTime get() = now()

    private companion object {
        const val MONTH_DAYS = 31
        const val DAYS_ASKED = 7
        const val STARTED = "started"
    }
}
