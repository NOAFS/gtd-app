// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Proposal
import gtd.core.ProposalKind
import kotlinx.coroutines.delay

/** How long a proposal has to be on the screen before it can be accepted. */
internal const val SEEN_MILLIS = 600L

/** How long the warning of what takes something out of sight has to be on the screen before going on. */
internal const val WARNED_SECONDS = 5

/** Shows exactly what would change, so that accepting has no surprises. */
@Composable
fun ProposalCard(ui: Ui, proposal: Proposal) {
    val store = ui.store
    val action = store.data.actions[proposal.action]
    val isPossible = store.isPossible(proposal)
    val left = store.waiting
    // This card can take the place of another under the finger. Nobody accepts what they have not seen.
    var isSeen by remember(proposal.id) { mutableStateOf(false) }
    var isWarning by remember(proposal.id) { mutableStateOf(false) }
    LaunchedEffect(proposal.id) {
        delay(SEEN_MILLIS)
        isSeen = true
    }
    Column {
        Hint(if (left == 1) t("Queda 1", "1 left") else t("Quedan $left", "$left left"))
        Hint(
            if (proposal.by.isBlank()) t("Propuesta de un asistente", "Suggested by an assistant")
            else t("Propuesta de «${proposal.by}»", "Suggested by “${proposal.by}”"),
        )
        Text(headline(proposal, action), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.titleLarge)
        for ((name, value) in details(ui, proposal, action)) {
            Text("$name: $value", Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
        }
        if (proposal.reason.isNotBlank()) Hint(t("Por qué: ", "Why: ") + proposal.reason)
        if (isPossible) {
            fun accept(measures: Map<String, Int> = emptyMap(), note: String = "") {
                val (_, undo) = store.accept(proposal, measures, note)
                ui.offerUndo(t("Aceptada", "Accepted"), undo)
            }
            MainButton(t("Aceptar", "Accept"), isSeen) {
                when {
                    store.hides(proposal) -> isWarning = true
                    proposal.kind == ProposalKind.DONE && action!!.measuresAsked.isNotEmpty() -> ui.noting = Noting(action, onSave = ::accept)
                    else -> accept()
                }
            }
            if (isWarning) HidingDialog(ui, proposal, action, { isWarning = false }) { accept() }
        } else {
            Hint(t("Ya no se puede: esa acción está hecha o borrada.", "It is no longer possible: that action is done or deleted."))
        }
        QuietButton(t("Descartar", "Discard")) { ui.offerUndo(t("Descartada", "Discarded"), store.delete(proposal)) }
    }
}

/** It cannot be turned off. The wait is for the person to read what will be gone, and not to accept it with the others. */
@Composable
private fun HidingDialog(ui: Ui, proposal: Proposal, action: Action?, onClose: () -> Unit, onAccept: () -> Unit) {
    var left by remember { mutableIntStateOf(WARNED_SECONDS) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1_000)
            left--
        }
    }
    val name = proposal.name ?: action?.name.orEmpty()
    val isDeleting = proposal.kind == ProposalKind.DELETE
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (isDeleting) t("¿Borrar «$name»?", "Delete “$name”?") else t("¿Llevar «$name» a un sitio cerrado?", "Move “$name” to a closed place?")) },
        text = {
            Text(
                if (isDeleting) t(
                    "Lo pide un asistente, no tú. Irá a la papelera, y a los 30 días se borrará para siempre.",
                    "An assistant asks for it, not you. It will go to the trash, and after 30 days it will be deleted for good.",
                ) else t(
                    "Lo pide un asistente, no tú. «${ui.store.data.place(proposal.place)?.name}» está cerrado, así que dejarás de ver la acción.",
                    "An assistant asks for it, not you. “${ui.store.data.place(proposal.place)?.name}” is closed, so you will no longer see the action.",
                ),
            )
        },
        confirmButton = {
            val accept = if (isDeleting) t("Borrar", "Delete") else t("Llevar", "Move")
            TextButton({
                onClose()
                onAccept()
            }, enabled = left == 0) { Text(if (left == 0) accept else "$accept ($left)") }
        },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

private fun headline(proposal: Proposal, action: Action?): String {
    val name = proposal.name.orEmpty()
    val current = action?.name.orEmpty()
    return when (proposal.kind) {
        ProposalKind.NEW_ACTION -> t("Nueva acción: $name", "New action: $name")
        ProposalKind.NEW_PROJECT -> t("Nuevo proyecto: $name", "New project: $name")
        ProposalKind.CHANGE -> t("Cambiar: $current", "Change: $current")
        ProposalKind.DONE -> t("Marcar como hecha: $current", "Mark as done: $current")
        ProposalKind.DELETE -> t("Borrar: $current", "Delete: $current")
        ProposalKind.SOMEDAY -> t("Dejar para algún día: $current", "Leave for someday: $current")
    }
}

/** What it says, with what there is now if it would be replaced. */
private fun details(ui: Ui, proposal: Proposal, action: Action?): List<Pair<String, String>> = buildList {
    if (proposal.kind == ProposalKind.DONE || proposal.kind == ProposalKind.SOMEDAY || proposal.kind == ProposalKind.DELETE) return@buildList
    fun <T> change(name: String, new: T?, old: T?, show: (T) -> String) {
        if (new == null || new == old) return
        add(name to if (old == null || show(old).isEmpty()) show(new) else "${show(old)} → ${show(new)}")
    }
    fun placeName(id: String) = ui.store.data.place(id)?.name ?: t("un sitio que ya no existe", "a place that no longer exists")
    if (proposal.kind == ProposalKind.CHANGE) change(t("Nombre", "Name"), proposal.name, action?.name) { it }
    change(t("En", "In"), proposal.place, action?.place, ::placeName)
    change(t("Fecha límite", "Deadline"), proposal.due, action?.due) { "${shortDate(it)}, ${it.year}" }
    change(t("Aparece el", "Appears on"), proposal.visibleFrom, action?.visibleFrom) { "${shortDate(it)}, ${it.year}" }
    change(t("Tiempo", "Time"), proposal.minutes, action?.minutes, ::duration)
    change(t("Importancia", "Importance"), proposal.importance, action?.importance, ui.store::nameOf)
    change(t("Nota", "Note"), proposal.note, action?.note) { it }
    if (proposal.steps.isNotEmpty()) {
        val name = if (proposal.kind == ProposalKind.NEW_PROJECT) t("Acciones", "Actions") else t("Pasos nuevos", "New steps")
        add(name to proposal.steps.joinToString("") { "\n• $it" })
    }
}
