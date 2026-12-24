// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Area
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import kotlinx.coroutines.delay

/** How long a proposal has to be on the screen before it can be accepted. */
internal const val SEEN_MILLIS = 600L

/** Shows exactly what would change, so that accepting has no surprises. */
@Composable
fun ProposalCard(ui: Ui, proposal: Proposal) {
    val store = ui.store
    val action = store.data.actions[proposal.action]
    val isPossible = store.isPossible(proposal)
    val left = store.waiting
    // This card can take the place of another under the finger. Nobody accepts what they have not seen.
    var isSeen by remember(proposal.id) { mutableStateOf(false) }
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
            MainButton(t("Aceptar", "Accept"), isSeen) {
                val (_, undo) = store.accept(proposal)
                ui.offerUndo(t("Aceptada", "Accepted"), undo)
            }
        } else {
            Hint(t("Ya no se puede: esa acción está hecha o borrada.", "It is no longer possible: that action is done or deleted."))
        }
        QuietButton(t("Descartar", "Discard")) { ui.offerUndo(t("Descartada", "Discarded"), store.delete(proposal)) }
    }
}

private fun headline(proposal: Proposal, action: Action?): String {
    val name = proposal.name.orEmpty()
    val current = action?.name.orEmpty()
    return when (proposal.kind) {
        ProposalKind.NEW_ACTION -> t("Nueva acción: $name", "New action: $name")
        ProposalKind.NEW_PROJECT -> t("Nuevo proyecto: $name", "New project: $name")
        ProposalKind.CHANGE -> t("Cambiar: $current", "Change: $current")
        ProposalKind.DONE -> t("Marcar como hecha: $current", "Mark as done: $current")
        ProposalKind.SOMEDAY -> t("Dejar para algún día: $current", "Leave for someday: $current")
    }
}

/** What it says, with what there is now if it would be replaced. */
private fun details(ui: Ui, proposal: Proposal, action: Action?): List<Pair<String, String>> = buildList {
    if (proposal.kind == ProposalKind.DONE || proposal.kind == ProposalKind.SOMEDAY) return@buildList
    fun <T> change(name: String, new: T?, old: T?, show: (T) -> String) {
        if (new == null || new == old) return
        add(name to if (old == null || show(old).isEmpty()) show(new) else "${show(old)} → ${show(new)}")
    }
    fun placeName(id: String) = when (val place = ui.store.data.place(id)) {
        is Project -> place.name
        is Area -> place.name
        else -> t("un sitio que ya no existe", "a place that no longer exists")
    }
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
