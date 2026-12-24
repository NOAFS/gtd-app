// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import kotlinx.datetime.LocalDate

/** A line of the home screen widget. */
data class WidgetRow(
    val actionId: String,
    val title: String,
    val note: String?,
    val isDone: Boolean,
    /** Something with steps left cannot be completed with a touch. */
    val needsApp: Boolean,
)

/** Today in the order of its screen: first what is left, and then what is done. */
fun AppStore.widgetRows(): List<WidgetRow> {
    val now = data.agenda.today(today)
    val left = now.pending.sortedBy { groupOf(it, today) }.map { p ->
        WidgetRow(p.action.id, titleOf(p.action, p.variant), noteOf(p, today), false, p.action.steps.values.any { !it.done })
    }
    val finished = now.done.filter { d -> left.none { it.actionId == d.action.id } }
        .map { WidgetRow(it.action.id, titleOf(it.action, it.variant), null, isDone = true, needsApp = false) }
    val advanced = now.advanced.map { WidgetRow(it.id, it.name, hasAdvancedText(), isDone = true, needsApp = false) }
    return left + advanced + finished
}

/** Completes what was asked for on [day], from a reminder that may have been there since then. */
fun AppStore.completeFor(day: LocalDate, actionId: String) {
    refreshDay()
    data.agenda.today(day).pending.firstOrNull { it.action.id == actionId }?.let { complete(it, day = day) }
}

/** Completes a line of the widget, or takes it back. The widget may be showing something old. */
fun AppStore.touchWidgetRow(actionId: String, wasDone: Boolean) {
    refreshDay()
    val now = data.agenda.today(today)
    if (wasDone) {
        now.done.firstOrNull { it.action.id == actionId }?.let { return undo(it, today) }
        now.advanced.firstOrNull { it.id == actionId }?.let { takeBackAdvance(it, today) }
    } else {
        now.pending.firstOrNull { it.action.id == actionId }?.let { complete(it, day = today) }
    }
}
