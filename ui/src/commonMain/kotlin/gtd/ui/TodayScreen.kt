// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Cadence
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Period
import gtd.core.at
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

internal enum class Group { TASK, ESSENTIAL, IMPORTANT, IMPROVEMENT, WIDE }

private fun titleOf(group: Group) = when (group) {
    Group.TASK -> t("Tarea del día", "Task of the day")
    Group.ESSENTIAL -> nameOf(Importance.ESSENTIAL)
    Group.IMPORTANT -> nameOf(Importance.IMPORTANT)
    Group.IMPROVEMENT -> nameOf(Importance.IMPROVEMENT)
    Group.WIDE -> t("Con más margen", "With more time")
}

internal fun groupOf(action: Action, day: LocalDate, isTaskOfTheDay: Boolean) = when {
    isTaskOfTheDay -> Group.TASK
    action.hasWideWindow(day) -> Group.WIDE
    action.importance == Importance.ESSENTIAL -> Group.ESSENTIAL
    action.importance == Importance.IMPORTANT -> Group.IMPORTANT
    else -> Group.IMPROVEMENT
}

private fun Action.hasWideWindow(day: LocalDate): Boolean {
    val routine = routine.at(day) ?: return false
    return routine.window != Period.DAY || routine.cadence is Cadence.Quota
}

private const val AVOID = "AVOID"

@Composable
fun TodayScreen(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val today = remember(store.data, day) { store.data.agenda.today(day) }
    val pending = today.pending.groupBy { groupOf(it.action, day, it.isTaskOfTheDay) }
    val done = today.done.groupBy { groupOf(it.action, day, it.isTaskOfTheDay) }
    var open by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var options by remember { mutableStateOf<Pending?>(null) }

    fun touch(p: Pending) {
        // With steps left, the touch shows them instead.
        if (p.action.steps.values.any { !it.done }) return ui.nav.open(Route.EditAction(p.action.id))
        ui.offerUndo(t("${p.action.name}, hecho", "${p.action.name}, done"), store.complete(p))
    }

    fun toggle(group: String) {
        open = if (group in open) open - group else open + group
    }

    fun LazyListScope.rows(group: Group) {
        val left = pending[group].orEmpty()
        val finished = done[group].orEmpty().filter { d -> left.none { it.action.id == d.action.id } }
        items(left.size, key = { "${group.name}-${left[it].action.id}" }) { i ->
            val p = left[i]
            ActionRow(titleOf(p.action, p.variant), noteOf(p, day), false, { touch(p) }, { options = p })
        }
        items(finished.size, key = { "${group.name}-${finished[it].action.id}" }) { i ->
            val d = finished[i]
            ActionRow(titleOf(d.action, d.variant), null, true, { store.undo(d) }, { ui.nav.open(Route.EditAction(d.action.id)) })
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "date") { DateHeader(ui) }

        if (pending[Group.TASK] != null || done[Group.TASK] != null) {
            item(key = "task") { GroupHeader(titleOf(Group.TASK), null) }
            rows(Group.TASK)
            item(key = "task-end") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
        } else if (day == store.today && store.data.agenda.next(day).isNotEmpty()) {
            item(key = "choose") {
                QuietButton(t("Elegir la tarea del día", "Choose the task of the day")) { ui.nav.open(Tab.NEXT) }
            }
        }

        if (today.pending.isEmpty()) {
            val isNew = store.data.actions.isEmpty()
            item(key = "nothing") {
                Empty(
                    if (isNew) t("Todavía no hay nada", "There is nothing yet") else t("Nada más por hoy", "Nothing else today"),
                    if (isNew) t("Toca + y escribe lo primero que tengas en la cabeza.", "Touch + and write the first thing on your mind.") else null,
                )
            }
        }

        for (group in listOf(Group.ESSENTIAL, Group.IMPORTANT, Group.IMPROVEMENT, Group.WIDE)) {
            val left = pending[group].orEmpty()
            val finished = done[group].orEmpty().count { d -> left.none { it.action.id == d.action.id } }
            if (left.size + finished == 0) continue
            val closable = group != Group.ESSENTIAL
            val isOpen = !closable || group.name in open
            item(key = group.name) {
                GroupHeader(
                    titleOf(group), t("$finished de ${left.size + finished}", "$finished of ${left.size + finished}"), isOpen,
                    onClick = if (closable) ({ toggle(group.name) }) else null,
                )
            }
            if (isOpen) rows(group)
        }

        if (today.avoid.isNotEmpty()) {
            item(key = AVOID) { GroupHeader(t("Evitar", "Avoid"), "${today.avoid.size}", AVOID in open) { toggle(AVOID) } }
            if (AVOID in open) {
                items(today.avoid.size, key = { "avoid-${today.avoid[it].action.id}" }) { i ->
                    val a = today.avoid[i]
                    AvoidRow(a.action.name, a.records.size, { store.takeBack(a) }) {
                        ui.offerUndo(t("${a.action.name}, anotado", "${a.action.name}, noted"), store.happened(a))
                    }
                }
            }
        }
    }

    options?.let { p -> OptionsSheet(ui, p, onClose = { options = null }) }
}

@Composable
private fun DateHeader(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val isToday = day == store.today
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 20.dp)) {
                val date = longDate(day)
                Text(
                    if (isToday) nameOf(Tab.TODAY) else date.replaceFirstChar { it.uppercase() },
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (isToday) Text(date, style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
            IconButton(
                { store.show(day.minus(1, DateTimeUnit.DAY)) },
                Modifier.semantics { contentDescription = t("Día anterior", "Previous day") },
            ) { BackIcon() }
            if (!isToday) {
                IconButton(
                    { store.show(day.plus(1, DateTimeUnit.DAY)) },
                    Modifier.semantics { contentDescription = t("Día siguiente", "Next day") },
                ) { ForwardIcon() }
            }
            MoreMenu {
                Item(
                    if (store.isMinimumDay) t("Volver al día normal", "Back to a normal day")
                    else t("Día mínimo", "Minimum day"),
                ) { store.setMinimumDay(!store.isMinimumDay) }
                Item(t("Buscar", "Search")) { ui.nav.open(Route.Search) }
                Item(t("Ajustes", "Settings")) { ui.nav.open(Route.Settings) }
            }
        }
        if (!isToday) QuietButton(t("Volver a hoy", "Back to today")) { store.show(store.today) }
        if (store.isMinimumDay) {
            Text(
                t("Día mínimo: solo lo esencial", "Minimum day: only the essential"),
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        ui.platform.calendar?.takeIf { store.showsAppointments }?.let { AppointmentsLine(ui, it) }
        ui.platform.sync?.let { syncWarning(it.view, store.db.now()) }?.let { status ->
            Text(
                status,
                Modifier.fillMaxWidth().clickable { ui.nav.open(Route.Sync) }.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
            )
        }
    }
}

fun titleOf(action: Action, variant: String?) = if (variant == null) action.name else "${action.name} · $variant"

internal fun noteOf(p: Pending, day: LocalDate): String? {
    val times = p.occasion?.times ?: 1
    val steps = p.action.steps.values
    return listOfNotNull(
        p.action.time?.let(::shortTime),
        (p.occasion?.start ?: p.action.due)?.takeIf { p.late }?.let { since(it, day) },
        t("último día", "last day").takeIf { p.lastChance },
        t("${p.doneTimes} de $times veces", "${p.doneTimes} of $times times").takeIf { times > 1 },
        p.action.quantity?.let { amount(it, p.action.unit) },
        t("${steps.count { it.done }} de ${steps.size} pasos", "${steps.count { it.done }} of ${steps.size} steps")
            .takeIf { steps.isNotEmpty() },
        p.action.minutes?.let(::duration),
    ).joinToString(" · ").ifEmpty { null }
}
