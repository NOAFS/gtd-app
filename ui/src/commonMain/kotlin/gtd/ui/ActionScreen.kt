// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Direction
import gtd.core.Gain
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Routine
import gtd.core.Status
import gtd.core.Step
import gtd.core.at
import gtd.core.isInInbox
import gtd.core.orderAfter
import gtd.core.ordersToMove
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private enum class Question { PLACE, DATE, TIME, ANOTHER_TIME, FROM, IMPORTANCE, MINUTES, WAITING, GOALS, GAINS }

/** Everything about an action. Each change is saved as it is made. */
@Composable
fun ActionScreen(ui: Ui, id: String) {
    val store = ui.store
    val data = store.data
    val action = data.actions[id]
    LaunchedEffect(action == null) { if (action == null) ui.nav.back() }
    if (action == null) return
    var asking by remember { mutableStateOf<Question?>(null) }
    // For ANOTHER_TIME: the reminder that is being changed, or null for a new one.
    var otherTime by remember { mutableStateOf<LocalTime?>(null) }
    var showMore by rememberSaveable {
        mutableStateOf(action.note.isNotBlank() || action.tags.isNotEmpty() || action.steps.isNotEmpty() || action.measuresAsked.isNotEmpty())
    }
    val today = store.today
    val status = action.statusAt(today)
    val routine = action.routine.at(today) ?: action.routine.values.lastOrNull()
    val isDone = !action.isRoutine && !Agenda.isOpen(action, data.records)

    // Here, because the answer of the system can arrive once the question is closed.
    val turnOnReminders = ui.platform.reminders?.let { rememberTurnOnReminders(ui, it) }

    fun change(edit: Action.() -> Action) {
        store.data.actions[id]?.let { store.save(it.edit()) }
    }

    Page(ui, if (action.isRoutine) t("Rutina", "Routine") else t("Acción", "Action"), actions = {
        MoreMenu {
            ItemsOf(ui, action, isDone) { asking = Question.WAITING }
        }
    }) {
        WithDoneCircle(ui, action, isDone) { hasCircle ->
            SavedText(action.name, null, { change { copy(name = it.trim()) } }, Modifier.weight(1f), required = true, start = if (hasCircle) 4.dp else 20.dp)
        }
        if (status != Status.ACTIVE) {
            Text(
                listOf(nameOf(status), action.waitingFor.takeIf { status == Status.WAITING }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(": "),
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (data.isInInbox(action, today)) {
            Hint(t("Está también en la bandeja, por si quieres darle un sitio o algo más.", "It is also in the inbox, in case you want to give it a place or something else."))
            QuietButton(t("Está bien así", "It is fine like this")) { ui.offerUndo(t("Aceptada", "Accepted"), store.acceptDated(action)) }
        }
        NewBlock()
        ValueRow(t("Sitio", "Place"), nameOfPlace(data.place(action.place))) { asking = Question.PLACE }
        ValueRow(
            t("Repetición", "Repeats"),
            routine?.let(::describe) ?: t("Una sola vez", "Only once"),
        ) { ui.nav.open(Route.EditRoutine(id)) }
        if (action.isSpaced(today) && status == Status.ACTIVE) {
            val next = remember(data, today) { data.agenda.comesBack(action, today) }
            if (next != null) ValueRow(t("Próximo repaso", "Next review"), relativeDate(maxOf(next, today), today)) { ui.nav.open(Route.History(id)) }
        }
        if (!action.isRoutine) {
            ValueRow(t("Fecha", "Date"), action.due?.let { relativeDate(it, today) } ?: t("Sin fecha", "No date")) {
                asking = Question.DATE
            }
        }
        TimeOfDay(ui, action, routine, turnOnReminders, { asking = Question.TIME }) {
            otherTime = it
            asking = Question.ANOTHER_TIME
        }
        ValueRow(t("Importancia", "Importance"), store.nameOf(action.importance)) { asking = Question.IMPORTANCE }
        ValueRow(t("Tiempo", "Time"), action.minutes?.let(::duration) ?: t("Sin estimar", "Not estimated")) { asking = Question.MINUTES }
        if (action.minutes != null) {
            val busy = remember(data, today) { fullDays(store.review, action, isNew = false) }
            if (busy.isNotEmpty()) Hint(busy.joinToString("\n"))
        }

        if (remember(data, today) { action.isRoutine && store.skipsNow(action).isNotEmpty() }) {
            ValueRow(t("Esta vez no toca", "Left out this time"), t("Deshacer", "Undo")) { store.takeBackSkips(action) }
        }
        if (action.isRoutine) HowItGoes(ui, action, routine)

        GroupHeader(t("Más opciones", "More options"), null, showMore) { showMore = !showMore }
        if (showMore) {
            MoreOptions(ui, action, routine, ::change) { asking = it }
        }
        if (!action.isRoutine) {
            Spacer(Modifier.afterBlock.height(16.dp))
            if (isDone) {
                QuietButton(t("Volver a abrir", "Open again")) { store.reopen(action) }
            } else {
                MainButton(t("Hecho", "Done")) {
                    ui.complete(Pending(action, null))
                    ui.nav.back()
                }
            }
        }
    }

    asking?.let { question ->
        Answer(ui, action, question, otherTime, { asking = null }, ::change) { if (store.remindsHere == null) turnOnReminders?.invoke() }
    }
}

/** The [name] with a circle at its left, as in every list, that marks the action or takes the mark back without leaving it. */
@Composable
private fun WithDoneCircle(ui: Ui, action: Action, isDone: Boolean, name: @Composable RowScope.(hasCircle: Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    val store = ui.store
    val now = remember(store.data, store.shownDay) { if (action.isRoutine) store.data.agenda.today(store.shownDay) else null }
    val pending = if (now == null) Pending(action, null).takeIf { !isDone } else (now.pending + now.paused).firstOrNull { it.action.id == action.id }
    val done = now?.done?.firstOrNull { it.action.id == action.id }
    // A routine that is not for this day has nothing to mark.
    val hasCircle = pending != null || done != null || isDone
    if (hasCircle) IconButton(
        { if (pending != null) ui.complete(pending) else if (done != null) store.undo(done) else store.reopen(action) },
        Modifier.padding(start = 8.dp).semantics {
            contentDescription = if (pending != null) t("Marcar como hecho", "Mark as done") else t("Deshacer", "Undo")
            toggleableState = ToggleableState(pending == null)
        },
    ) { CheckCircle(pending == null) }
    name(hasCircle)
}

@Composable
private fun MenuScope.ItemsOf(ui: Ui, action: Action, isDone: Boolean, onWait: () -> Unit) {
    val store = ui.store
    val status = action.statusAt(store.today)
    if (status != Status.ACTIVE) Item(t("Activar", "Activate")) { store.setStatus(action, Status.ACTIVE) }
    if (status != Status.WAITING) Item(t("Poner a la espera", "Set as waiting"), onWait)
    if (status != Status.PAUSED) Item(if (action.isRoutine) t("Pausar", "Pause") else t("Algún día", "Someday")) {
        store.setStatus(action, Status.PAUSED)
    }
    if (action.isRoutine && status != Status.CLOSED) Item(t("Retirar", "Retire")) { store.setStatus(action, Status.CLOSED) }
    Item(t("Historial", "History")) { ui.nav.open(Route.History(action.id)) }
    if (!isDone) ItemsToMove(ui, action)
    Item(t("Copiar enlace", "Copy link")) { ui.copyLink(action) }
    Item(t("Borrar", "Delete")) {
        ui.offerUndo(t("${action.name}, borrada", "${action.name}, deleted"), store.delete(action))
    }
}

@Composable
private fun TimeOfDay(
    ui: Ui, action: Action, routine: Routine?, turnOnReminders: (() -> Unit)?,
    onChange: () -> Unit, onChangeOther: (LocalTime?) -> Unit,
) {
    val store = ui.store
    val isAsked = action.isRoutine && routine?.direction != Direction.AVOID || action.due != null || action.time != null
    if (!isAsked) return
    ValueRow(t("Hora", "Time of day"), action.time?.let(::shortTime) ?: t("Sin hora", "None"), onChange)
    val time = action.time ?: return
    for (other in action.otherTimes) ValueRow(t("Otro aviso", "Another reminder"), shortTime(other)) { onChangeOther(other) }
    if ((action.otherTimes + time).any { it.hour < store.data.settings.changeHour }) {
        val due = action.due.takeIf { !action.isRoutine }
        Hint(
            if (due == null) t("De madrugada, al final del día que toca.", "In the small hours, at the end of its day.")
            else t("La madrugada del ${shortDate(due)} al ${shortDate(due.plus(1, DateTimeUnit.DAY))}.", "In the small hours, from ${shortDate(due)} to ${shortDate(due.plus(1, DateTimeUnit.DAY))}."),
        )
    }
    QuietButton(t("Añadir otro aviso", "Add another reminder")) { onChangeOther(null) }
    if (turnOnReminders != null && store.remindsHere == false) {
        Hint(here("Los avisos están apagados en este teléfono.", "Reminders are off on this phone."))
        QuietButton(t("Encender los avisos", "Turn on the reminders"), turnOnReminders)
    }
}

/** How often it has been done lately. */
@Composable
private fun HowItGoes(ui: Ui, action: Action, routine: Routine?) {
    val data = ui.store.data
    val today = ui.store.today
    val c = remember(data, today) {
        // As its project and areas leave it, so that what they paused is not a miss.
        val inPlace = data.actionsInPlace.first { it.id == action.id }
        data.agenda.consistency(inPlace, today.minus(28, DateTimeUnit.DAY), today, today)
    }
    if (c.fulfilled + c.missed > 0) {
        val what = if (routine?.direction == Direction.AVOID) t("Superado", "Overcome") else t("Hecho", "Done")
        ValueRow(what, nameOf(c)) { ui.nav.open(Route.History(action.id)) }
    }
}

/** What most actions do not need, so it starts closed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreOptions(ui: Ui, action: Action, routine: Routine?, change: (Action.() -> Action) -> Unit, ask: (Question) -> Unit) {
    val store = ui.store
    val data = store.data
    val today = store.today
    SavedText(action.note, t("Nota", "Note"), { change { copy(note = it) } })
    Steps(data.agenda.withStepsOn(store.shownDay, action), { store.data.actions[action.id]?.let { now -> store.toggleStep(now, it) } }, change)
    if (routine?.direction != Direction.AVOID) Measures(store, action, change)
    GroupHeader(t("Etiquetas", "Tags"), null)
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (tag in action.tags.keys.mapNotNull { data.tags[it] }) {
            InputChip(true, { change { copy(tags = tags - tag.id) } }, { Text(tag.name) }, trailingIcon = { CloseIcon() })
        }
        for (tag in data.tags.values.filter { it.id !in action.tags }.sortedBy { it.name.lowercase() }) {
            InputChip(false, { change { copy(tags = tags + (tag.id to true)) } }, { Text(tag.name) })
        }
    }
    AddField(t("Nueva etiqueta", "New tag")) { name ->
        val tag = store.tag(name)
        change { copy(tags = tags + (tag.id to true)) }
    }
    NewBlock()
    if (data.goals.isNotEmpty() && data.settings.goals) ValueRow(t("Ayuda a", "It helps"), namesOf(action.goals, store)) { ask(Question.GOALS) }
    if (data.settings.attributes || data.settings.coins) {
        ValueRow(t("Al hacerlo suma", "Doing it gives"), describe(action.gains.at(today), store)) { ask(Question.GAINS) }
    }
    if (!action.isRoutine) {
        ValueRow(
            t("No enseñar hasta", "Do not show until"),
            action.visibleFrom?.let { relativeDate(it, today) } ?: t("Se ve ya", "Shown now"),
        ) { ask(Question.FROM) }
    }
}

/** Asks for one of the values and changes it. */
@Composable
private fun Answer(
    ui: Ui, action: Action, question: Question, otherTime: LocalTime?,
    close: () -> Unit, change: (Action.() -> Action) -> Unit, onTimeSet: () -> Unit,
) {
    val store = ui.store
    val today = store.today
    when (question) {
        Question.PLACE -> PlaceDialog(ui, onClose = close) { change { copy(place = it, order = store.nextOrder(it), gains = gains.ifEmpty { store.gainsIn(it) }, inInbox = inInbox && it == null) } }
        Question.DATE -> DateDialog(action.due, onClose = close, onClear = { store.reschedule(action, due = null) }) { store.reschedule(action, due = it) }
        Question.TIME -> TimeDialog(action.time, close) { time ->
            change { at(time) }
            if (time != null) onTimeSet()
        }
        Question.ANOTHER_TIME -> {
            val last = (action.otherTimes + (action.time ?: LocalTime(9, 0))).max()
            TimeDialog(otherTime, close, t("Otro aviso", "Another reminder"), LocalTime((last.hour + 1) % 24, last.minute)) { time ->
                change { alsoAt(otherTime, time) }
                if (time != null) onTimeSet()
            }
        }
        Question.FROM -> DateDialog(action.visibleFrom, onClose = close, onClear = { store.reschedule(action, visibleFrom = null) }) {
            store.reschedule(action, visibleFrom = it)
        }
        Question.IMPORTANCE -> ListDialog(t("Importancia", "Importance"), close) {
            for (one in Importance.entries) {
                OptionRow(store.nameOf(one)) {
                    change { copy(importance = one) }
                    close()
                }
            }
        }
        Question.MINUTES -> TimeDialog(t("¿Cuánto se tarda?", "How long does it take?"), action.minutes, onClose = close) { change { copy(minutes = it) } }
        Question.WAITING -> AskDialog(
            t("¿A quién o qué esperas?", "Who or what are you waiting for?"), action.waitingFor, canBeEmpty = true, onClose = close,
        ) { store.setStatus(action, Status.WAITING, it) }
        Question.GOALS -> GoalsDialog(ui, action.goals, close) { change { copy(goals = it) } }
        Question.GAINS -> GainDialog(ui, action.gains.at(today) ?: Gain(), close) { change { copy(gains = gains + (today to it)) } }
    }
}

@Composable
private fun Steps(action: Action, onToggle: (String) -> Unit, change: (Action.() -> Action) -> Unit) {
    val steps = action.steps.entries.sortedWith(compareBy({ it.value.order }, { it.key }))
    var held by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    if (steps.isNotEmpty()) GroupHeader(t("Pasos", "Steps"), "${steps.count { it.value.done }} / ${steps.size}")
    fun move(from: Int, to: Int) {
        val orders = ordersToMove(steps.map { it.value.order }, from, to).mapKeys { (i) -> steps[i].key }
        change { copy(steps = this.steps.mapValues { (id, step) -> step.copy(order = orders[id] ?: step.order) }) }
    }
    Sortable(steps, { it.key }, { it.value.name }, ::move) { _, (id, step) ->
        Box(Modifier.weight(1f)) { ActionRow(step.name, null, step.done, onClick = { onToggle(id) }, onLongClick = { held = id }) }
    }
    if (steps.isNotEmpty()) Hint(t("Mantén pulsado un paso para cambiarlo o borrarlo.", "Hold a step to change it or delete it."))
    AddField(t("Añadir un paso", "Add a step")) { name ->
        change { copy(steps = this.steps + (Database.newId() to Step(name, this.steps.values.orderAfter { it.order }))) }
    }
    held?.let { id ->
        val at = steps.indexOfFirst { it.key == id }
        // Another phone may have deleted it.
        if (at < 0) return@let
        ListDialog(steps[at].value.name, { held = null }) {
            OptionRow(t("Cambiar el nombre", "Rename")) {
                renaming = id
                held = null
            }
            OptionRow(t("Borrar", "Delete")) {
                change { copy(steps = this.steps - id) }
                held = null
            }
        }
    }
    renaming?.let { id ->
        AskDialog(t("Nombre", "Name"), action.steps[id]?.name.orEmpty(), onClose = { renaming = null }) { name ->
            change { copy(steps = this.steps.mapValues { if (it.key == id) it.value.copy(name = name) else it.value }) }
        }
    }
}
