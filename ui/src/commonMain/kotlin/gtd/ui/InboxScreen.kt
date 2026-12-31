// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Capture
import gtd.core.Pending

/** What waits, to look at it without having to decide anything. */
@Composable
fun InboxScreen(ui: Ui) {
    val store = ui.store
    val notes = store.inbox
    val dated = store.dated
    if (notes.isEmpty() && dated.isEmpty()) {
        Page(ui, t("Bandeja", "Inbox")) { Clarify(ui) }
        return
    }
    val suggested = store.proposals.size
    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Bandeja", "Inbox"))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "help") { Hint(t("Toca una nota para decidir qué es.", "Touch a note to decide what it is.")) }
            if (suggested > 0) item(key = "suggested") {
                ValueRow(t("Propuestas de asistentes", "Suggested by assistants"), "$suggested") { ui.nav.open(Route.Clarify()) }
            }
            items(notes.size, key = { notes[it].id }) { i ->
                val note = notes[i]
                InBlock(i == 0, i == notes.lastIndex) {
                    OptionRow(note.text, relativeDate(note.created, store.today).replaceFirstChar { it.uppercase() }, lines = 3) {
                        ui.nav.open(Route.Clarify(note.id))
                    }
                }
            }
            if (dated.isNotEmpty()) item(key = "dated") { GroupHeader(t("Con fecha", "With a date"), "${dated.size}") }
            items(dated.size, key = { dated[it].id }) { i ->
                val action = dated[i]
                InBlock(i == 0, i == dated.lastIndex) {
                    OptionRow(action.name, whenOf(ui, action).replaceFirstChar { it.uppercase() }) { ui.nav.open(Route.Clarify(action.id)) }
                }
            }
            if (notes.size + dated.size > 1) item(key = "all") {
                QuietButton(t("Aclararlas una tras otra", "Clarify them one after another")) { ui.nav.open(Route.Clarify()) }
            }
        }
    }
}

/** Decides what the note with this [id] is and goes back, or does so with all of them. */
@Composable
fun ClarifyScreen(ui: Ui, id: String?) = Page(ui, t("Aclarar", "Clarify")) {
    if (id == null) Clarify(ui)
    else ui.store.data.captures[id]?.let { ClarifyNote(ui, it, onAnswer = ui.nav::leave) }
        ?: ui.store.dated.firstOrNull { it.id == id }?.let { AcceptDated(ui, it, onAnswer = ui.nav::leave) }
        ?: Empty(t("Esta nota ya no está en la bandeja", "This note is no longer in the inbox"))
}

/** Decides what each captured note is, one at a time. */
@Composable
fun Clarify(ui: Ui) {
    val store = ui.store
    store.proposals.firstOrNull()?.let {
        ProposalCard(ui, it)
        return
    }
    val capture = store.inbox.firstOrNull()
    val dated = store.dated
    if (capture == null && dated.isEmpty()) {
        Empty(
            t("La bandeja está vacía", "The inbox is empty"),
            t("Lo que captures esperará aquí hasta que decidas qué es.", "What you capture will wait here until you decide what it is."),
        )
        return
    }
    val left = store.data.captures.size + dated.size
    Hint(if (left == 1) t("Queda 1", "1 left") else t("Quedan $left", "$left left"))
    if (capture != null) ClarifyNote(ui, capture) else AcceptDated(ui, dated.first())
}

private fun whenOf(ui: Ui, action: Action): String =
    listOfNotNull(action.due?.let { relativeDate(it, ui.store.today) }, action.time?.let(::shortTime)).joinToString(" · ")

/** What was noted with a date is already an action. It can stay like that or get the rest. */
@Composable
private fun AcceptDated(ui: Ui, action: Action, onAnswer: () -> Unit = {}) = Column {
    val store = ui.store
    Text(action.name, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
    if (action.note.isNotBlank()) Hint(action.note)
    store.namesOf(action.tags)?.let { Hint(it) }
    if (action.due != null) Hint(t("Fecha: ", "Date: ") + whenOf(ui, action) + t(". Sale en Hoy ese día.", ". It appears in Today on that day."))
    AnswerButton(t("Está bien así", "It is fine like this")) {
        ui.offerUndo(t("Aceptada", "Accepted"), store.acceptDated(action))
        onAnswer()
    }
    AnswerButton(t("Darle un sitio o más detalles", "Give it a place or more details")) {
        ui.offerUndo(t("Aceptada", "Accepted"), store.acceptDated(action))
        onAnswer()
        ui.nav.open(Route.EditAction(action.id))
    }
    if (!action.isRoutine) AnswerButton(t("Ya está hecho", "It is already done")) {
        ui.complete(Pending(action, null))
        onAnswer()
    }
    AnswerButton(t("Tirar", "Throw away")) {
        ui.offerUndo(t("Tirado: ", "Thrown away: ") + action.name, store.delete(action))
        onAnswer()
    }
}

/** Asks what [capture] is. [onAnswer] is called before opening what it has become. */
@Composable
private fun ClarifyNote(ui: Ui, capture: Capture, onAnswer: () -> Unit = {}) {
    val store = ui.store
    var starting by remember { mutableStateOf<Capture?>(null) }
    fun answer(what: Clarified, text: String) {
        val (created, undo) = store.clarify(capture, what)
        ui.offerUndo("$text: ${capture.text.lines().first()}", undo)
        onAnswer()
        // A new action often needs a place or a date, and the snackbar leads back here.
        if (created is Action && what == Clarified.ACTION) ui.nav.open(Route.EditAction(created.id))
    }
    Column {
        Text(
            capture.text,
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        store.namesOf(capture.tags)?.let { Hint(it) }
        Hint(t("¿Qué es?", "What is it?"))
        AnswerButton(t("Una acción", "One action")) {
            ui.offerUndo(t("Ya está en Siguientes", "It is now in Next"), store.clarify(capture, Clarified.ACTION).second)
            onAnswer()
        }
        AnswerButton(t("Una acción, con fecha o detalles", "One action, with a date or details")) { answer(Clarified.ACTION, t("Acción", "Action")) }
        AnswerButton(t("Un proyecto, con varias acciones", "A project, with several actions")) { starting = capture }
        if (store.data.settings.goals) AnswerButton(t("Un objetivo", "A goal")) {
            val (goal, undo) = store.clarify(capture, Clarified.GOAL)
            ui.offerUndo(t("Objetivo creado", "Goal created"), undo)
            onAnswer()
            goal?.let { ui.nav.open(Route.ShowGoal(it.id)) }
        }
        AnswerButton(t("Algún día", "Someday")) { answer(Clarified.SOMEDAY, t("Algún día", "Someday")) }
        AnswerButton(t("Ya está hecho", "It is already done")) { answer(Clarified.ALREADY_DONE, t("Hecho", "Done")) }
        AnswerButton(t("Tirar", "Throw away")) { answer(Clarified.DISCARDED, t("Tirado", "Thrown away")) }
    }
    starting?.let { one ->
        AskDialog(
            t("¿Cuál es la primera acción?", "What is the first action?"), canBeEmpty = true, onClose = { starting = null },
        ) { first ->
            val (created, undo) = store.clarify(one, Clarified.PROJECT, firstAction = first)
            ui.offerUndo(t("Proyecto creado", "Project created"), undo)
            onAnswer()
            created?.let { ui.nav.open(Route.ShowPlace(it.id)) }
        }
    }
}

@Composable
private fun AnswerButton(text: String, onClick: () -> Unit) = OutlinedButton(
    onClick,
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).heightIn(min = 52.dp),
    shape = MaterialTheme.shapes.medium,
) { Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge) }
