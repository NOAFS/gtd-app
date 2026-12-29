// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import gtd.core.Action
import gtd.core.Pending
import kotlinx.datetime.LocalDate

/** A line of the home screen widget. */
data class WidgetRow(
    val actionId: String,
    val title: String,
    /** Without its duration, which is apart because a widget can leave it out. */
    val note: String?,
    val isDone: Boolean,
    /** Something with steps left cannot be completed with a touch. */
    val needsApp: Boolean,
    /** The title that it goes under inside its group. Only what is paused has them: the groups that it had before. */
    val part: String? = null,
    /** It has something to note, so a touch asks for it, as in Today, instead of completing or taking back. */
    val asks: Boolean = false,
    val duration: String? = null,
)

/** Lines that go together, as in Today. */
data class WidgetGroup(
    /** The same whatever the language. */
    val name: String,
    val title: String,
    val rows: List<WidgetRow>,
) {
    /** Neither what is done nor what a rest pauses is asked for. */
    val isAsked: Boolean get() = name != DONE && name != PAUSED

    /** What is not done yet, which is what its title counts. All of it in what is done. */
    val count: Int get() = if (name == DONE) rows.size else rows.count { !it.isDone }

    /** The lines under each title inside this group, in their order. All together, without a title, if it has none. */
    val parts: Map<String?, List<WidgetRow>> get() = rows.groupBy { it.part }

    companion object {
        const val PAUSED = "PAUSED"
        const val DONE = "DONE"
    }
}

/**
 * Something just completed in the widget. It is saved as done, but its line stays where it was for a
 * moment, marked, so that the person sees it and can take it back with another touch.
 */
class WidgetHeld(
    internal val row: WidgetRow,
    /** Where it was, with the lines that there were. */
    internal val group: WidgetGroup,
    val undo: Undo,
) {
    val actionId: String get() = row.actionId
}

/** Today in the order of its screen: first what is left, with what is [held] among it, then what a rest pauses, and then what is done. */
fun AppStore.widgetGroups(held: List<WidgetHeld> = emptyList()): List<WidgetGroup> {
    val ids = held.map { it.actionId }
    val groups = groupsNow().map { group -> group.copy(rows = group.rows.filter { it.actionId !in ids }) }.associateByTo(LinkedHashMap()) { it.name }
    for (h in held) {
        val rows = groups[h.group.name]?.rows.orEmpty()
        // After the nearest line that it had above and is still there.
        val above = h.group.rows.map { it.actionId }.takeWhile { it != h.actionId }
        val at = rows.indexOfLast { it.actionId in above } + 1
        groups[h.group.name] = h.group.copy(rows = rows.take(at) + h.row + rows.drop(at))
    }
    val order = Group.entries.map { it.name } + WidgetGroup.PAUSED + WidgetGroup.DONE
    return groups.values.filter { it.rows.isNotEmpty() }.sortedBy { order.indexOf(it.name) }
}

private fun AppStore.groupsNow(): List<WidgetGroup> {
    val now = data.agenda.today(today)
    fun row(p: Pending) = WidgetRow(p.action.id, titleOf(p.action, p.variant), noteOf(p, today, withDuration = false), false, p.action.steps.values.any { !it.done }, asks = p.action.asks, duration = p.action.minutes?.let(::duration))
    val left = now.pending.groupBy { groupOf(it, today) }.entries.sortedBy { it.key }
        .map { (group, pending) -> WidgetGroup(group.name, titleOf(group), pending.map(::row)) }
    val paused = WidgetGroup(WidgetGroup.PAUSED, pausedText(), now.paused.sortedBy { groupOf(it, today) }.map { row(it).copy(part = titleOf(groupOf(it, today))) })
    val finished = now.done.filter { d -> now.pending.none { it.action.id == d.action.id } }
        .map { WidgetRow(it.action.id, titleOf(it.action, it.variant), null, isDone = true, needsApp = false, asks = it.action.measuresAsked.isNotEmpty()) }
    val advanced = now.advanced.map { WidgetRow(it.id, it.name, hasAdvancedText(), isDone = true, needsApp = false) }
    val done = WidgetGroup(WidgetGroup.DONE, t("Hechas", "Done"), advanced + finished)
    return (left + paused + done).filter { it.rows.isNotEmpty() }
}

/** Completes a line of the widget, to be [held] with those that already are. Null if there is nothing to do. */
fun AppStore.completeInWidget(actionId: String, held: List<WidgetHeld>, measures: Map<String, Double>? = null, note: String = ""): WidgetHeld? {
    refreshDay()
    val group = widgetGroups(held).firstOrNull { g -> g.name != WidgetGroup.DONE && g.rows.any { it.actionId == actionId && !it.isDone } } ?: return null
    val pending = data.agenda.today(today).toDo(actionId) ?: return null
    // For that moment another touch only takes it back.
    val row = group.rows.first { it.actionId == actionId }.copy(isDone = true, asks = false)
    return WidgetHeld(row, group, complete(pending, day = today, measures = measures ?: pending.action.usualValues, note = note))
}

/**
 * What a line of the widget asks for, alone, over the home screen: to complete it, with [onComplete], or
 * to change what was noted if it is already done. Null if it is neither, because the widget showed something old.
 */
fun AppStore.notingInWidget(actionId: String, onComplete: (Map<String, Double>, String) -> Unit): Noting? {
    refreshDay()
    val now = data.agenda.today(today)
    now.toDo(actionId)?.let { return Noting(it.action, onSave = onComplete) }
    val done = now.done.firstOrNull { it.action.id == actionId } ?: return null
    return Noting(done.action, done.measures, done.note, onUndo = { undo(done, today) }) { measures, note -> note(done, measures, note) }
}

/** [onClose] comes before what [noting] does. */
@Composable
fun NotingInWidget(noting: Noting, onClose: () -> Unit) = NotingDialog(noting, onClose)

fun AppStore.widgetRows(): List<WidgetRow> = widgetGroups().flatMap { it.rows }

/** Completes what was asked for on [day], from a reminder that may have been there since then. */
fun AppStore.completeFor(day: LocalDate, actionId: String, measures: Map<String, Double>? = null, note: String = "") {
    refreshDay()
    data.agenda.toDo(day, actionId)?.let { complete(it, day = day, measures = measures ?: it.action.usualValues, note = note) }
}

/**
 * What touching a reminder shows to complete something on [day], alone, over whatever there is, with what it asks
 * for if there is anything. Null if there is nothing to do any more.
 */
fun AppStore.notingFor(day: LocalDate, actionId: String, onOpen: () -> Unit, onComplete: (Map<String, Double>, String) -> Unit): Noting? {
    refreshDay()
    return data.agenda.toDo(day, actionId)?.let { Noting(it.action, onOpen = onOpen, onSave = onComplete) }
}

/** Completes a line of the widget, or takes it back. The widget may be showing something old. */
fun AppStore.touchWidgetRow(actionId: String, wasDone: Boolean) {
    refreshDay()
    val now = data.agenda.today(today)
    if (wasDone) {
        now.done.firstOrNull { it.action.id == actionId }?.let { return undo(it, today) }
        now.advanced.firstOrNull { it.id == actionId }?.let { takeBackAdvance(it, today) }
    } else {
        now.toDo(actionId)?.let { complete(it, day = today) }
    }
}
