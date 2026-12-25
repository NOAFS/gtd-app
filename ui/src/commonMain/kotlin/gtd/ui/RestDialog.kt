// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import gtd.core.Rest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus

private enum class RestQuestion { FROM, REASON, OWN_REASON }

private const val MANY_REASONS = 6

/** Holidays or a bad week. What is paused does not count as missed. */
@Composable
internal fun RestDialog(ui: Ui, onClose: () -> Unit) {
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
