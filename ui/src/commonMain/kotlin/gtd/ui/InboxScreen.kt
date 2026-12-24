// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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

@Composable
fun InboxScreen(ui: Ui) = Page(ui, t("Bandeja", "Inbox")) { Clarify(ui) }

/** Decides what each captured note is, one at a time. */
@Composable
fun Clarify(ui: Ui) {
    val store = ui.store
    store.proposals.firstOrNull()?.let {
        ProposalCard(ui, it)
        return
    }
    val capture = store.inbox.firstOrNull()
    var starting by remember { mutableStateOf<Capture?>(null) }
    if (capture == null) {
        Empty(
            t("La bandeja está vacía", "The inbox is empty"),
            t("Lo que captures esperará aquí hasta que decidas qué es.", "What you capture will wait here until you decide what it is."),
        )
        return
    }
    val left = store.data.captures.size
    fun answer(what: Clarified, text: String) {
        val (created, undo) = store.clarify(capture, what)
        ui.offerUndo("$text: ${capture.text.lines().first()}", undo)
        // A new action often needs a place or a date, and the snackbar leads back here.
        if (created is Action && what == Clarified.ACTION) ui.nav.open(Route.EditAction(created.id))
    }
    Column {
        Hint(if (left == 1) t("Queda 1", "1 left") else t("Quedan $left", "$left left"))
        Text(
            capture.text,
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Hint(t("¿Qué es?", "What is it?"))
        AnswerButton(t("Una acción", "One action")) { store.clarify(capture, Clarified.ACTION).also { ui.offerUndo(t("Ya está en Siguientes", "It is now in Next"), it.second) } }
        AnswerButton(t("Una acción, con fecha o detalles", "One action, with a date or details")) { answer(Clarified.ACTION, t("Acción", "Action")) }
        AnswerButton(t("Un proyecto, con varias acciones", "A project, with several actions")) { starting = capture }
        if (store.data.settings.goals) AnswerButton(t("Un objetivo", "A goal")) {
            val (goal, undo) = store.clarify(capture, Clarified.GOAL)
            ui.offerUndo(t("Objetivo creado", "Goal created"), undo)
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
