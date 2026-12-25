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
import gtd.core.Capture
import gtd.core.DayChoice
import gtd.core.Done
import gtd.core.Entity
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Horizon
import gtd.core.Importance
import gtd.core.Origin
import gtd.core.Pending
import gtd.core.Period
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Rest
import gtd.core.Review
import gtd.core.Rewards
import gtd.core.Status
import gtd.core.Step
import gtd.core.Tag
import gtd.core.Timeline
import gtd.core.at
import gtd.core.effectiveDay
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import gtd.core.occasions
import gtd.core.routineFor
import gtd.core.startOf
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus

/** Puts back what was just done. */
typealias Undo = () -> Unit

/** What a captured note turns out to be. */
enum class Clarified { ACTION, PROJECT, GOAL, SOMEDAY, ALREADY_DONE, DISCARDED }

/** What the screens read and do. Every action is saved at once and returns how to undo it. */
class AppStore(val db: Database, private val now: () -> LocalDateTime) {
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

    /** Whether the last change could not be saved, normally because the phone is full. */
    var hasFailed by mutableStateOf(false)
        private set

    fun forgetFailure() {
        hasFailed = false
    }

    private fun write(block: Database.Edit.() -> Unit): Boolean = trying { db.write(block) }

    private fun setLocal(key: String, value: String?): Boolean = trying { db.setLocal(key, value) }

    /** A failed write leaves everything as it was, so the app can go on once the person knows. */
    private fun trying(work: () -> Unit): Boolean {
        try {
            work()
            return true
        } catch (e: Exception) {
            println("Could not be saved: $e")
            hasFailed = true
            return false
        }
    }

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
        if (action == null || !action.isRoutine || action.steps.values.none { it.done }) return add(record)
        // The steps of something that repeats start again the next time.
        val restarted = action.copy(steps = action.steps.mapValues { it.value.copy(done = false) })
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
        val pending = data.agenda.today(day).pending.firstOrNull { it.action.id == routine } ?: return null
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

    /** The last task that advanced in the days before the one on screen, if it is still open. */
    val taskToGoOnWith: Action? get() = (1..DAYS_TO_GO_ON).firstNotNullOfOrNull { back ->
        data.days[shownDay.minus(back, DateTimeUnit.DAY).toString()]?.advanced?.keys?.firstNotNullOfOrNull { data.actions[it] }
    }?.takeIf { Agenda.isOpen(it, data.records) && it.statusAt(shownDay) == Status.ACTIVE }

    /** Ticks a step. The last one completes the action, if it is its turn. */
    fun toggleStep(action: Action, step: String) {
        val agenda = data.agenda
        val before = agenda.withStepsOn(shownDay, action)
        val now = before.steps[step] ?: return
        val new = before.copy(steps = before.steps + (step to now.copy(done = !now.done, occasion = agenda.occasionOn(shownDay, action))))
        save(new)
        if (new.steps.values.any { !it.done }) return
        val pending = if (action.isRoutine) data.agenda.today(shownDay).pending.firstOrNull { it.action.id == action.id }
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

    private fun cancelling(actionId: String, records: Set<String>, day: LocalDate) =
        Record(Database.newId(), actionId, RecordType.UNDONE, day, 0, cancels = records)

    private fun record(
        action: Action,
        type: RecordType,
        occasion: LocalDate?,
        day: LocalDate = shownDay,
        variant: String? = null,
        postponedTo: LocalDate? = null,
        quantity: Double? = null,
    ) = Record(Database.newId(), action.id, type, day, 0, occasion, postponedTo, variant, quantity)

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
    val openAreas: List<Area> get() = data.areas.values.filter { it.status.at(today) != Status.CLOSED }

    /** Puts [actions] in [place], after what there is and in the order given. [created] is the place, if it is new. */
    fun move(actions: List<Action>, place: String?, created: Area? = null): Undo {
        val first = nextOrder(place)
        val gains = gainsIn(place)
        val moved = actions.mapIndexed { i, a -> a.copy(place = place, order = first + i, gains = a.gains.ifEmpty { gains }) }
        return save(*(listOfNotNull(created) + moved).toTypedArray())
    }

    /** Deletes a project with what is in it. What was in an area stays, without a place. */
    fun deletePlace(place: Entity): Undo {
        val inside = if (place is Project) data.actions.values.filter { it.place == place.id } else emptyList()
        return delete(place, *inside.toTypedArray())
    }

    private fun <T : Entity> current(entity: T): T? = data.all(Kinds.of(entity))[entity.id]

    fun recentlyDeleted(): List<Entity> = db.deletedInLastDays(30)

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

    /** What the nearest area that says something proposes. */
    fun gainsIn(place: String?): Timeline<Gain> =
        data.placesAbove(place).firstNotNullOfOrNull { (it as? Area)?.gain }?.takeIf { !it.isEmpty }?.let { mapOf(today to it) }.orEmpty()

    fun nextOrder(place: String?) = (data.actions.values.filter { it.place == place }.maxOfOrNull { it.order } ?: 0.0) + 1

    private fun choice(day: LocalDate) = data.days[day.toString()] ?: DayChoice(day.toString())

    fun chooseTaskOfTheDay(action: Action?): Undo = save(choice(shownDay).copy(task = action?.id))

    /** From [from] until the day before [back], only what [rest] says is asked for. What there was outside those days stays. */
    fun rest(rest: Rest, back: LocalDate, from: LocalDate = today, reason: String = ""): Undo {
        require(from < back) { "A rest needs at least one day" }
        fun <T> Timeline<T>.during(value: T, none: T) =
            filterKeys { it < from || it > back } + mapOf(from to value, back to (at(back) ?: none))
        val settings = data.settings
        return save(settings.copy(rests = settings.rests.during(rest, Rest.NONE), restReasons = settings.restReasons.during(reason, "")))
    }

    fun endRest(): Undo = save(
        data.settings.copy(
            rests = data.settings.rests.filterKeys { it < today } + (today to Rest.NONE),
            restReasons = data.settings.restReasons.filterKeys { it < today } + (today to ""),
        ),
    )

    val restReason: String get() = data.settings.restReasons.at(today).orEmpty()

    /** The reasons that the person has given before, the last ones first. */
    val pastRestReasons: List<String>
        get() = data.settings.restReasons.entries.sortedByDescending { it.key }.map { it.value }.filter { it.isNotBlank() }.distinct()

    /** The rest under way, with the day it ends. */
    val resting: Pair<Rest, LocalDate?>? get() {
        val rests = data.settings.rests
        val now = rests.at(today)?.takeIf { it != Rest.NONE } ?: return null
        return now to rests.keys.filter { it > today }.minOrNull()
    }

    val isMinimumDay: Boolean get() = choice(shownDay).minimum

    fun setMinimumDay(on: Boolean): Undo = save(choice(shownDay).copy(minimum = on))

    /** Finds a tag by its name, whatever its capitals, or creates it. */
    fun tag(name: String): Tag {
        val clean = name.trim().trimStart('#', '@')
        return data.tags.values.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: Tag(Database.newId(), clean).also { save(it) }
    }

    private var reviewSteps by mutableStateOf(Horizon.entries.associateWith { db.local(stepKey(it))?.toIntOrNull() ?: 0 })

    private fun stepKey(horizon: Horizon) = "reviewStep.${horizon.name.lowercase()}"

    /** Where a review was left halfway. */
    fun reviewStep(horizon: Horizon): Int = reviewSteps.getValue(horizon)

    /** For a week whose review day will not do. */
    fun bringReviewForward() {
        save(plan(startOf(Period.WEEK, today)).copy(early = true))
    }

    fun goToReviewStep(horizon: Horizon, step: Int) {
        setLocal(stepKey(horizon), "$step")
        reviewSteps = reviewSteps + (horizon to step)
    }

    // Capturing

    var draft: String
        get() = db.local(DRAFT).orEmpty()
        set(value) {
            setLocal(DRAFT, value.ifEmpty { null })
        }

    /** Changes when a text comes from outside, so that a box that is already open shows it. */
    var arrivals by mutableStateOf(0)
        private set

    /** What was being written stays, and [text] goes below it, as far as it fits: any app or page can send it, many times. */
    fun addToDraft(text: String) {
        val before = draft
        draft = listOf(before, text.take((MAX_DRAFT - before.length).coerceAtLeast(0))).filter { it.isNotBlank() }.joinToString("\n")
        arrivals++
    }

    /**
     * With a date it is already clear what it is, so it does not go through the inbox. Returns
     * false if it could not be saved. Then it is still in [draft].
     */
    fun capture(text: String, origin: Origin = Origin.APP, due: LocalDate? = null): Boolean {
        val clean = text.trim()
        val noted = Capture(Database.newId(), clean, today, origin, db.now())
        val new = if (due == null) noted else noted.titleAndNote().let { (name, note) -> newAction(name).copy(note = note, due = due) }
        if (clean.isNotEmpty() && !write { put(new) }) return false
        draft = ""
        return true
    }

    val inbox: List<Capture> get() = data.captures.values.sortedWith(compareBy({ it.time }, { it.id }))

    private fun Capture.titleAndNote() = text.lines().let { it.first().trim() to it.drop(1).joinToString("\n").trim() }

    /** Turns [capture] into what it is. Returns what was created, if anything, and how to undo it. */
    fun clarify(capture: Capture, answer: Clarified, firstAction: String = "", place: String? = null): Pair<Entity?, Undo> {
        val (name, note) = capture.titleAndNote()
        val project = Project(Database.newId(), name, today, place, note = note, noteDate = today.takeIf { note.isNotEmpty() })
        val action = newAction(name, place).copy(note = note)
        val created: List<Entity> = when (answer) {
            Clarified.DISCARDED -> emptyList()
            Clarified.PROJECT -> listOfNotNull(
                project,
                firstAction.takeIf { it.isNotBlank() }?.let { newAction(it, project.id).copy(gains = gainsIn(place)) },
            )
            Clarified.GOAL -> listOf(Goal(Database.newId(), name, today, place, note = note))
            Clarified.SOMEDAY -> listOf(action.copy(status = mapOf(today to Status.PAUSED)))
            else -> listOf(action)
        }
        write {
            delete(capture)
            created.forEach(::put)
            if (answer == Clarified.ALREADY_DONE) add(record(action, RecordType.DONE, null, day = today))
        }
        return created.firstOrNull() to {
            write {
                created.forEach(::delete)
                put(capture)
            }
        }
    }

    /** What assistants suggest, the oldest first. */
    val proposals: List<Proposal> get() = data.proposals.values.sortedWith(compareBy({ it.time }, { it.id }))

    /** How many things wait in the inbox for the person to decide. */
    val waiting: Int get() = data.captures.size + data.proposals.size

    /** Whether [proposal] still makes sense: what it is about may have been done or deleted meanwhile. */
    fun isPossible(proposal: Proposal): Boolean = when (proposal.kind) {
        ProposalKind.NEW_ACTION, ProposalKind.NEW_PROJECT -> !proposal.name.isNullOrBlank()
        ProposalKind.CHANGE, ProposalKind.SOMEDAY -> data.actions[proposal.action] != null
        ProposalKind.DONE -> data.actions[proposal.action]?.let { pendingToday(it) } != null
    }

    private fun pendingToday(action: Action): Pending? =
        if (action.isRoutine) data.agenda.today(today).pending.firstOrNull { it.action.id == action.id }
        else Pending(action, null).takeIf { Agenda.isOpen(action, data.records) }

    /** Does what [proposal] says. Returns the action or project it leaves, and how to undo it. */
    fun accept(proposal: Proposal): Pair<Entity?, Undo> {
        // A second tap finds it already answered.
        if (proposal.id !in data.proposals || !isPossible(proposal)) return null to {}
        val place = proposal.place?.takeIf { data.place(it) != null }
        val isNew = proposal.kind == ProposalKind.NEW_ACTION || proposal.kind == ProposalKind.NEW_PROJECT
        val before = if (isNew) null else data.actions[proposal.action]
        val steps = proposal.steps.mapIndexed { i, name -> name to i + 1.0 }
        fun Action.withDetails() = copy(
            name = proposal.name ?: name,
            note = proposal.note ?: note,
            due = proposal.due ?: due,
            visibleFrom = proposal.visibleFrom ?: visibleFrom,
            minutes = proposal.minutes ?: minutes,
            importance = proposal.importance ?: importance,
            place = place ?: this.place,
            steps = this.steps + (this.steps.values.maxOfOrNull { it.order } ?: 0.0).let { last ->
                steps.associate { (name, order) -> Database.newId() to Step(name, last + order) }
            },
        )
        val new: List<Entity> = when (proposal.kind) {
            ProposalKind.NEW_ACTION -> listOf(newAction(proposal.name!!, place).withDetails())
            ProposalKind.NEW_PROJECT -> {
                val note = proposal.note.orEmpty()
                val project = Project(Database.newId(), proposal.name!!, today, place, note = note, noteDate = today.takeIf { note.isNotEmpty() })
                listOf(project) + steps.map { (name, order) -> newAction(name, project.id).copy(order = order) }
            }
            ProposalKind.CHANGE -> listOf(before!!.withDetails())
            ProposalKind.SOMEDAY -> listOf(before!!.copy(status = before.status + (today to Status.PAUSED)))
            ProposalKind.DONE -> emptyList()
        }
        // As in reschedule, new dates replace the day to which it had been postponed.
        val hasDates = proposal.kind == ProposalKind.CHANGE && (proposal.due != null || proposal.visibleFrom != null)
        val postponed = if (!hasDates) emptyList() else data.records.of(before!!.id).filter { it.type == RecordType.POSTPONED }
        val done = if (proposal.kind == ProposalKind.DONE) complete(pendingToday(before!!)!!, day = today) else null
        write {
            delete(proposal)
            for (entity in new) if (before == null) put(entity) else put(entity, from = before)
            if (postponed.isNotEmpty()) add(cancelling(before!!.id, postponed.mapTo(HashSet()) { it.id }, today))
        }
        return (new.firstOrNull() ?: before) to {
            done?.invoke()
            write {
                for (entity in new) if (before == null) delete(entity) else put(before, from = entity)
                postponed.forEach { add(it.copy(id = Database.newId())) }
                put(proposal)
            }
        }
    }

    /** As the person calls it. */
    fun nameOf(importance: Importance): String = data.settings.importanceNames[importance.name]?.ifBlank { null } ?: usualName(importance)

    /** What the clock says, for what does not go by whole days. */
    val time: LocalDateTime get() = now()

    /** The groups of Today that are open. They stay so, to not have to open them every time. */
    var openGroups by mutableStateOf(db.local(OPEN_GROUPS)?.split(' ')?.toSet().orEmpty())
        private set

    fun toggleGroup(group: String) {
        openGroups = if (group in openGroups) openGroups - group else openGroups + group
        setLocal(OPEN_GROUPS, openGroups.joinToString(" ").ifEmpty { null })
    }

    /** How the actions of Next are put together. Each phone has its own. */
    var grouping by mutableStateOf(Grouping.entries.firstOrNull { it.name == db.local(GROUPING) } ?: Grouping.NONE)
        private set

    fun groupBy(new: Grouping) {
        setLocal(GROUPING, new.name)
        grouping = new
    }

    /** Each phone decides, because each has its own calendars. */
    var showsAppointments by mutableStateOf(db.local(APPOINTMENTS) != null)
        private set

    fun showAppointments(on: Boolean) {
        setLocal(APPOINTMENTS, "yes".takeIf { on })
        showsAppointments = on
    }

    /** The calendars whose appointments are not wanted on this phone. */
    var hiddenCalendars by mutableStateOf(db.local(HIDDEN_CALENDARS)?.split('\n')?.toSet().orEmpty())
        private set

    fun showCalendar(id: String, on: Boolean) {
        hiddenCalendars = if (on) hiddenCalendars - id else hiddenCalendars + id
        setLocal(HIDDEN_CALENDARS, hiddenCalendars.joinToString("\n").ifEmpty { null })
    }

    /** Whether this phone gives reminders. Null if the person has not said. */
    var remindsHere by mutableStateOf(db.local(REMINDERS)?.let { it == "yes" })
        private set

    /** What the system needs to do when [remindsHere] changes. */
    var onRemindersChanged: () -> Unit = {}

    fun remindHere(on: Boolean) {
        setLocal(REMINDERS, if (on) "yes" else "no")
        remindsHere = on
        onRemindersChanged()
    }

    /** Each phone has its own, because each screen is different. */
    var look by mutableStateOf(Look.entries.firstOrNull { it.name == db.local(LOOK) } ?: Look.SYSTEM)
        private set

    fun changeLook(new: Look) {
        setLocal(LOOK, new.name)
        look = new
    }

    var accent by mutableStateOf(Accent.read(db.local(ACCENT)) ?: Accent.GREEN)
        private set

    /** What the widgets need to do when [accent] changes. */
    var onAccentChanged: () -> Unit = {}

    fun changeAccent(new: Accent, isFinal: Boolean = true) {
        accent = new
        if (!isFinal) return
        setLocal(ACCENT, "$new")
        onAccentChanged()
    }

    // Importing

    /** How many things of the last import are still there, to be able to take it back. */
    val imported: List<Entity>
        get() {
            val ids = db.local(IMPORTED)?.split(' ')?.toSet() ?: return emptyList()
            return Kinds.all.flatMap { kind -> data.all(kind).filterKeys { it in ids }.values }
        }

    fun import(entities: List<Entity>) {
        setLocal(IMPORTED, entities.joinToString(" ") { it.id })
        save(*entities.toTypedArray())
    }

    fun undoImport() {
        delete(*imported.toTypedArray())
        setLocal(IMPORTED, null)
    }

    private companion object {
        const val IMPORTED = "imported"
        const val MAX_DRAFT = 100_000
        const val LOOK = "look"
        const val ACCENT = "accent"
        const val OPEN_GROUPS = "openGroups"
        const val GROUPING = "nextGrouping"
        const val APPOINTMENTS = "appointments"
        const val HIDDEN_CALENDARS = "hiddenCalendars"
        const val REMINDERS = "reminders"
        private const val MONTH_DAYS = 31
        private const val DAYS_TO_GO_ON = 7
        const val DRAFT = "draft"
        const val STARTED = "started"
    }
}
