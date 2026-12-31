// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Capture
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Origin
import gtd.core.Pending
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.RecordType
import gtd.core.Status
import gtd.core.Step
import gtd.core.isInInbox
import gtd.core.momentOf
import gtd.data.Database
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** What a captured note turns out to be. */
enum class Clarified { ACTION, PROJECT, GOAL, SOMEDAY, ALREADY_DONE, DISCARDED }

/**
 * With a date it is already an action that appears on its day, and it is in the inbox too, to add
 * the rest or accept it like that. Returns false if it could not be saved. Then it is still in [draft].
 */
fun AppStore.capture(text: String, origin: Origin = Origin.APP, due: LocalDate? = null, time: LocalTime? = null, tags: Set<String> = emptySet()): Boolean {
    val clean = text.trim()
    val noted = Capture(Database.newId(), clean, today, origin, db.now(), tags.associateWith { true })
    val new = if (due == null) noted else noted.titleAndNote().let { (name, note) -> newAction(name).copy(note = note, due = due, time = time, inInbox = true, tags = noted.tags) }
    if (clean.isNotEmpty() && !write { put(new) }) return false
    draft = ""
    return true
}

/** Whether [time] has not come yet in the day of today. */
internal fun AppStore.isStillToCome(time: LocalTime): Boolean = momentOf(today, time, data.settings.changeHour) > this.time

val AppStore.inbox: List<Capture> get() = data.captures.values.sortedWith(compareBy({ it.time }, { it.id }))

/** What was noted with a date and still has to be looked at, the nearest first. */
val AppStore.dated: List<Action> get() = data.actions.values.filter { data.isInInbox(it, today) }.sortedWith(compareBy({ it.due }, { it.time }, { it.order }))

/** Takes [action] out of the inbox, as it is. */
fun AppStore.acceptDated(action: Action): Undo = save(action.copy(inInbox = false))

/** The names of [tags], as they are read below something, or null if there are none. */
internal fun AppStore.namesOf(tags: Map<String, Boolean>): String? =
    tags.keys.mapNotNull { data.tags[it]?.name }.sortedBy { it.lowercase() }.joinToString(" ") { "#$it" }.ifEmpty { null }

private fun Capture.titleAndNote() = text.lines().let { it.first().trim() to it.drop(1).joinToString("\n").trim() }

/** Turns [capture] into what it is. Returns what was created, if anything, and how to undo it. */
fun AppStore.clarify(capture: Capture, answer: Clarified, firstAction: String = "", place: String? = null): Pair<Entity?, Undo> {
    val (name, note) = capture.titleAndNote()
    val project = Project(Database.newId(), name, today, place, note = note, noteDate = today.takeIf { note.isNotEmpty() })
    val action = newAction(name, place).copy(note = note, tags = capture.tags)
    val created: List<Entity> = when (answer) {
        Clarified.DISCARDED -> emptyList()
        Clarified.PROJECT -> listOfNotNull(
            project,
            firstAction.takeIf { it.isNotBlank() }?.let { newAction(it, project.id).copy(gains = gainsIn(place), tags = capture.tags) },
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
val AppStore.proposals: List<Proposal> get() = data.proposals.values.sortedWith(compareBy({ it.time }, { it.id }))

/** How many things wait in the inbox for the person to decide. */
val AppStore.waiting: Int get() = data.captures.size + dated.size + data.proposals.size

/** Whether [proposal] still makes sense: what it is about may have been done or deleted meanwhile. */
fun AppStore.isPossible(proposal: Proposal): Boolean = when (proposal.kind) {
    ProposalKind.NEW_ACTION, ProposalKind.NEW_PROJECT -> !proposal.name.isNullOrBlank()
    ProposalKind.CHANGE, ProposalKind.SOMEDAY, ProposalKind.DELETE -> data.actions[proposal.action] != null
    ProposalKind.DONE -> data.actions[proposal.action]?.let { pendingToday(it) } != null
}

private fun AppStore.pendingToday(action: Action): Pending? =
    if (action.isRoutine) data.agenda.today(today).toDo(action.id)
    else Pending(action, null).takeIf { Agenda.isOpen(action, data.records) }

/** Whether [proposal] takes something out of sight: it deletes it, or puts it in a place that is closed. */
fun AppStore.hides(proposal: Proposal): Boolean =
    proposal.kind == ProposalKind.DELETE || data.placesAbove(proposal.place).any { it.statusAt(today) == Status.CLOSED }

/** Does what [proposal] says. Returns the action or project it leaves, and how to undo it. */
fun AppStore.accept(proposal: Proposal, measures: Map<String, Double>? = null, note: String = ""): Pair<Entity?, Undo> {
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
        ProposalKind.DONE, ProposalKind.DELETE -> emptyList()
    }
    // As in reschedule, new dates replace the day to which it had been postponed.
    val hasDates = proposal.kind == ProposalKind.CHANGE && (proposal.due != null || proposal.visibleFrom != null)
    val postponed = if (!hasDates) emptyList() else data.records.of(before!!.id).filter { it.type == RecordType.POSTPONED }
    val done = if (proposal.kind == ProposalKind.DONE) complete(pendingToday(before!!)!!, day = today, measures = measures ?: before.usualValues, note = note) else null
    val restore = if (proposal.kind == ProposalKind.DELETE) delete(before!!) else null
    write {
        delete(proposal)
        for (entity in new) if (before == null) put(entity) else put(entity, from = before)
        if (postponed.isNotEmpty()) add(cancelling(before!!.id, postponed.mapTo(HashSet()) { it.id }, today))
    }
    return (new.firstOrNull() ?: before) to {
        done?.invoke()
        restore?.invoke()
        write {
            for (entity in new) if (before == null) delete(entity) else put(before, from = entity)
            postponed.forEach { add(it.copy(id = Database.newId())) }
            put(proposal)
        }
    }
}
