// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Done
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.startOf
import gtd.core.taskByOrder
import gtd.core.Period
import gtd.core.Rest
import gtd.core.routineFor
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

internal enum class Group { TASK, ESSENTIAL, IMPORTANT, IMPROVEMENT, WIDE }

internal fun AppStore.titleOf(group: Group) = when (group) {
    Group.TASK -> t("Tarea del día", "Task of the day")
    Group.ESSENTIAL -> nameOf(Importance.ESSENTIAL)
    Group.IMPORTANT -> nameOf(Importance.IMPORTANT)
    Group.IMPROVEMENT -> nameOf(Importance.IMPROVEMENT)
    Group.WIDE -> t("Con más margen", "With more time")
}

internal fun groupOf(p: Pending, day: LocalDate) = groupOf(p.action, day, p.isTaskOfTheDay, p.isPressing)

private fun groupOf(d: Done, day: LocalDate) = groupOf(d.action, day, d.isTaskOfTheDay, d.wasPressing)

/** What had margin goes with the rest once it has none, so that it is not left behind in a closed group. */
private fun groupOf(action: Action, day: LocalDate, isTaskOfTheDay: Boolean, isPressing: Boolean) = when {
    isTaskOfTheDay -> Group.TASK
    !isPressing && action.routineFor(day)?.isWide == true -> Group.WIDE
    action.importance == Importance.ESSENTIAL -> Group.ESSENTIAL
    action.importance == Importance.IMPORTANT -> Group.IMPORTANT
    else -> Group.IMPROVEMENT
}

private const val AVOID = "AVOID"
private const val DONE = "DONE"

internal fun hasAdvancedText() = t("Has avanzado. Sigue abierta.", "It advanced. It is still open.")

@Composable
fun TodayScreen(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val today = remember(store.data, day) { store.data.agenda.today(day) }
    val pending = today.pending.groupBy { groupOf(it, day) }
    val done = today.done.groupBy { groupOf(it, day) }
    val open = store.openGroups
    var isChoosingTask by remember { mutableStateOf(false) }
    var isAskingRoutine by remember { mutableStateOf<Action?>(null) }
    var options by remember { mutableStateOf<Pending?>(null) }

    fun touch(p: Pending) {
        // With steps left, the touch shows them instead.
        if (p.action.steps.values.any { !it.done }) return ui.nav.open(Route.EditAction(p.action.id))
        ui.complete(p)
    }

    fun advance(action: Action) = ui.offerUndo(t("Hecho por hoy. La tarea sigue abierta.", "Done for today. The task is still open."), store.advance(action))

    fun LazyListScope.rows(group: Group, goesOn: Boolean = false) {
        val left = pending[group].orEmpty()
        items(left.size, key = { "${group.name}-${left[it].action.id}" }) { i ->
            val p = left[i]
            InBlock(i == 0, i == left.lastIndex && !goesOn) {
                ActionRow(titleOf(p.action, p.variant), noteOf(p, day), false, { touch(p) }, { options = p })
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "date") { DateHeader(ui) }

        val task = pending[Group.TASK]?.firstOrNull()?.action
        if (task != null) {
            item(key = "task") { GroupHeader(store.titleOf(Group.TASK), null) }
            rows(Group.TASK, goesOn = !task.isRoutine)
            if (!task.isRoutine) item(key = "advance") {
                InBlock(isFirst = false, isLast = true) {
                    QuietButton(t("He avanzado", "I made progress")) { if (store.data.settings.taskRoutine == null && today.pending.any { it.action.isRoutine }) isAskingRoutine = task else advance(task) }
                }
            }
        } else if (day == store.today && store.data.settings.taskOfTheDay && store.data.agenda.next(day).isNotEmpty() && done[Group.TASK] == null && today.advanced.isEmpty()) {
            val last = store.taskToGoOnWith
            val next = if (last == null) store.data.taskByOrder(day) else null
            if (last != null) item(key = "go-on") {
                QuietButton(t("Seguir con «${last.name}»", "Go on with “${last.name}”")) { store.chooseTaskOfTheDay(last) }
            }
            if (next != null) item(key = "by-order") {
                QuietButton(t("Tarea del día: ¿«${next.name}»?", "Task of the day: “${next.name}”?")) { store.chooseTaskOfTheDay(next) }
            }
            item(key = "choose") {
                QuietButton(if (next == null) t("Elegir la tarea del día", "Choose the task of the day") else t("Elegir otra", "Choose another")) { isChoosingTask = true }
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
            if (left.isEmpty()) continue
            val closable = group != Group.ESSENTIAL
            val isOpen = !closable || group.name in open
            item(key = group.name) {
                GroupHeader(
                    store.titleOf(group), t("$finished de ${left.size + finished}", "$finished of ${left.size + finished}"), isOpen,
                    onClick = if (closable) ({ store.toggleGroup(group.name) }) else null,
                )
            }
            if (isOpen) rows(group)
        }

        if (today.avoid.isNotEmpty()) {
            item(key = AVOID) { GroupHeader(t("Evitar", "Avoid"), "${today.avoid.size}", AVOID in open) { store.toggleGroup(AVOID) } }
            if (AVOID in open) {
                items(today.avoid.size, key = { "avoid-${today.avoid[it].action.id}" }) { i ->
                    val a = today.avoid[i]
                    InBlock(i == 0, i == today.avoid.lastIndex) {
                        AvoidRow(a.action.name, a.records.size, { store.takeBack(a) }, { ui.nav.open(Route.EditAction(a.action.id)) }) {
                            ui.offerUndo(t("${a.action.name}, anotado", "${a.action.name}, noted"), store.happened(a))
                        }
                    }
                }
            }
        }

        val finished = today.done.filter { d -> today.pending.none { it.action.id == d.action.id } }.sortedBy { groupOf(it, day) }
        val count = finished.size + today.advanced.size
        if (count > 0) {
            item(key = DONE) { GroupHeader(t("Hechas", "Done"), "$count", DONE in open) { store.toggleGroup(DONE) } }
            if (DONE in open) {
                items(today.advanced.size, key = { "advanced-${today.advanced[it].id}" }) { i ->
                    val a = today.advanced[i]
                    InBlock(i == 0, i == count - 1) {
                        ActionRow(a.name, hasAdvancedText(), true, { store.takeBackAdvance(a) }, { ui.nav.open(Route.EditAction(a.id)) })
                    }
                }
                items(finished.size, key = { "done-${finished[it].action.id}" }) { i ->
                    val d = finished[i]
                    InBlock(i == 0 && today.advanced.isEmpty(), i == finished.lastIndex) {
                        val asks = d.action.measuresAsked.isNotEmpty()
                        ActionRow(
                            titleOf(d.action, d.variant),
                            noted(d.action, d.measures, d.note) ?: t("Sin anotar nada. Toca para hacerlo.", "Nothing noted. Touch to do it.").takeIf { asks },
                            true,
                            { if (asks) ui.changeNoted(d) else store.undo(d) },
                            { ui.nav.open(Route.EditAction(d.action.id)) },
                            clickLabel = if (asks) t("Cambiar lo anotado", "Change what was noted") else t("Deshacer", "Undo"),
                        )
                    }
                }
            }
        }
    }

    isAskingRoutine?.let { action ->
        RoutineOfTheTaskDialog(ui, today.pending.map { it.action }.filter { it.isRoutine }, { isAskingRoutine = null }) {
            store.save(store.data.settings.copy(taskRoutine = it?.id.orEmpty()))
            advance(action)
        }
    }
    options?.let { p -> OptionsSheet(ui, p, onClose = { options = null }) }
    if (isChoosingTask) {
        val possible = today.pending.map { it.action }.filter { !it.isRoutine } + store.data.agenda.next(day)
        val first = store.data.candidates(store.plan(startOf(Period.WEEK, day))).mapTo(HashSet()) { it.id }
        TaskOfTheDayDialog(ui, possible.sortedBy { it.id !in first }) { isChoosingTask = false }
    }
}

/** Which routine is done by working on the task of the day. [onChoose] gets null for none. */
@Composable
internal fun RoutineOfTheTaskDialog(ui: Ui, routines: List<Action>, onClose: () -> Unit, onChoose: (Action?) -> Unit) =
    ListDialog(t("¿Qué rutina cumples con esto?", "Which routine does this fulfil?"), onClose) {
        fun choose(action: Action?) {
            onClose()
            onChoose(action)
        }
        Hint(
            t(
                "Se marcará al avanzar en la tarea del día o al terminarla. Se cambia en Ajustes, en Funciones.",
                "It will be marked when the task of the day advances or is finished. You can change it in Settings, in Features.",
            ),
        )
        OptionRow(t("Ninguna", "None")) { choose(null) }
        for (action in routines.sortedBy { !it.name.contains(t("tarea", "task"), ignoreCase = true) }) OptionRow(action.name) { choose(action) }
    }

/** Choosing with a touch. In the list of Next, a touch would complete the action instead. */
@Composable
private fun TaskOfTheDayDialog(ui: Ui, actions: List<Action>, onClose: () -> Unit) = ListDialog(t("Tarea del día", "Task of the day"), onClose) {
    for (action in actions.take(MANY_TASKS)) {
        OptionRow(action.name) {
            ui.store.chooseTaskOfTheDay(action)
            onClose()
        }
    }
    if (actions.size > MANY_TASKS) Hint(t("Para elegir otra, mantenla pulsada en Siguientes.", "To choose another one, hold it in Next."))
}

internal const val MANY_TASKS = 40

private enum class RestQuestion { FROM, REASON, OWN_REASON }

private const val MANY_REASONS = 6

/** Holidays or a bad week. What is paused does not count as missed. */
@Composable
private fun RestDialog(ui: Ui, onClose: () -> Unit) {
    val store = ui.store
    var rest by remember { mutableStateOf<Rest?>(null) }
    var from by remember { mutableStateOf(store.today) }
    var reason by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<RestQuestion?>(null) }
    val chosen = rest
    val back = { asking = null }
    when {
        chosen != null -> DateDialog(null, first = from.plus(1, DateTimeUnit.DAY), onClose = onClose) { store.rest(chosen, it, from, reason) }
        asking == RestQuestion.FROM -> DateDialog(from, last = store.today, onClose = back) { from = it }
        asking == RestQuestion.REASON -> ListDialog(t("Motivo", "Reason"), back) {
            val usual = listOf(t("Vacaciones", "Holidays"), t("Enfermedad", "Illness"))
            for (one in (store.pastRestReasons.take(MANY_REASONS) + usual).distinct()) OptionRow(one) {
                reason = one
                back()
            }
            OptionRow(t("Otro", "Another")) { asking = RestQuestion.OWN_REASON }
            if (reason.isNotEmpty()) OptionRow(t("Ninguno", "None")) {
                reason = ""
                back()
            }
        }
        asking == RestQuestion.OWN_REASON -> AskDialog(t("Motivo", "Reason"), onClose = back) { reason = it }
        else -> ListDialog(t("Descansar", "Rest"), onClose) {
            Hint(t("Lo que quede en pausa no cuenta como fallo. Elige qué pausar y luego el día en que vuelves.", "What is paused does not count as missed. Choose what to pause, and then the day you come back."))
            ValueRow(t("Desde", "From"), relativeDate(from, store.today)) { asking = RestQuestion.FROM }
            ValueRow(t("Motivo", "Reason"), reason.ifEmpty { t("Ninguno", "None") }) { asking = RestQuestion.REASON }
            OptionRow(t("Dejar solo lo esencial", "Keep only the essential")) { rest = Rest.ONLY_ESSENTIAL }
            OptionRow(t("Pausarlo todo", "Pause everything")) { rest = Rest.EVERYTHING }
        }
    }
}

@Composable
private fun DateHeader(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val isToday = day == store.today
    var isRestAsked by remember { mutableStateOf(false) }
    var isDayAsked by remember { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f)
                    .clickable(role = Role.Button, onClickLabel = t("Ir a otro día", "Go to another day")) { isDayAsked = true }
                    .heightIn(min = 48.dp).padding(start = 20.dp),
                verticalArrangement = Arrangement.Center,
            ) {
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
            IconButton(
                { if (isToday) ui.nav.open(Route.Upcoming) else store.show(day.plus(1, DateTimeUnit.DAY)) },
                Modifier.semantics { contentDescription = if (isToday) t("Próximos días", "Coming days") else t("Día siguiente", "Next day") },
            ) { ForwardIcon() }
            MoreMenu {
                Item(
                    if (store.isMinimumDay) t("Volver al día normal", "Back to a normal day")
                    else t("Día mínimo", "Minimum day"),
                ) { store.setMinimumDay(!store.isMinimumDay) }
                if (store.resting == null) Item(t("Descansar hasta…", "Rest until…")) { isRestAsked = true }
                Item(t("Buscar", "Search")) { ui.nav.open(Route.Search) }
                Item(t("Ajustes", "Settings")) { ui.nav.open(Route.Settings) }
            }
        }
        if (isDayAsked) DateDialog(day, last = store.today, onClose = { isDayAsked = false }, onPick = store::show)
        if (isRestAsked) RestDialog(ui) { isRestAsked = false }
        store.resting?.let { (rest, back) ->
            val until = back?.let { t(" hasta el ", " until ") + longDate(it) }.orEmpty()
            Text(
                (if (rest == Rest.EVERYTHING) t("Todo en pausa", "Everything paused") else t("Solo lo esencial", "Only the essential")) + until +
                    store.restReason.let { if (it.isEmpty()) "" else " · $it" },
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            QuietButton(t("Volver ya", "Come back now")) { store.endRest() }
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
        if (isToday && remember(store.data, day) { store.review.isTimely }) {
            QuietButton(t("Toca la revisión semanal", "It is time for the weekly review")) { ui.nav.open(Tab.REVIEW) }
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
