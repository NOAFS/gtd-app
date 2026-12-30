// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Rest
import gtd.core.RestChoice
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus

private enum class RestQuestion { REASON, OWN_REASON, FROM, WHAT, ALSO, BACK }

private const val MANY_REASONS = 6

/** Holidays or a bad week. What is paused does not count as missed. It changes the rest under way, if there is one. */
@Composable
internal fun RestDialog(ui: Ui, onClose: () -> Unit) {
    val store = ui.store
    val old = remember { store.resting }
    var choice by remember { mutableStateOf(old?.choice ?: RestChoice(Rest.ONLY_ESSENTIAL)) }
    var from by remember { mutableStateOf(old?.from ?: store.today) }
    var back by remember { mutableStateOf(old?.back) }
    var reason by remember { mutableStateOf(old?.reason.orEmpty()) }
    var asking by remember { mutableStateOf<RestQuestion?>(null) }
    val done = { asking = null }

    fun because(new: String) {
        reason = new
        store.data.settings.restChoices[new]?.let { choice = it }
        done()
    }

    when (asking) {
        RestQuestion.REASON -> ListDialog(t("Motivo", "Reason"), done) {
            val usual = listOf(t("Vacaciones", "Holidays"), t("Enfermedad", "Illness"))
            for (one in (store.pastRestReasons.take(MANY_REASONS) + usual).distinct()) {
                OptionRow(one, store.data.settings.restChoices[one]?.let(store::describe)) { because(one) }
            }
            OptionRow(t("Otro", "Another")) { asking = RestQuestion.OWN_REASON }
            if (reason.isNotEmpty()) OptionRow(t("Ninguno", "None")) { because("") }
        }
        RestQuestion.OWN_REASON -> AskDialog(t("Motivo", "Reason"), onClose = done) { because(it) }
        RestQuestion.FROM -> DateDialog(from, last = store.today, onClose = done) { from = it }
        RestQuestion.WHAT -> ListDialog(t("Qué se pausa", "What is paused"), done) {
            for (one in listOf(Rest.ONLY_ESSENTIAL, Rest.EVERYTHING, Rest.CHOSEN)) OptionRow(nameOf(one)) {
                choice = choice.copy(rest = one)
                asking = if (one == Rest.CHOSEN && store.namesOf(choice.also).isEmpty()) RestQuestion.ALSO else null
            }
        }
        RestQuestion.ALSO -> ListDialog(t("Áreas y etiquetas en pausa", "Paused areas and tags"), done, closeText = t("Listo", "Done")) {
            val all = store.pausable()
            Hint(
                if (all.isEmpty()) t("Todavía no tienes áreas ni etiquetas. Puedes crearlas en Áreas.", "You have no areas or tags yet. You can create them in Areas.")
                else t(
                    "Por ejemplo, una etiqueta para lo que solo puedes hacer en casa. Un área pausa también lo que tiene dentro.",
                    "For example, a tag for what you can only do at home. An area also pauses what is inside it.",
                ),
            )
            for ((id, name, depth) in all) Row(Modifier.padding(start = (depth * 16).dp)) {
                SwitchRow(name, null, id in choice.also) { choice = choice.copy(also = if (it) choice.also + id else choice.also - id) }
            }
        }
        RestQuestion.BACK -> DateDialog(back, first = from.plus(1, DateTimeUnit.DAY), onClose = done) {
            if (old == null) {
                store.rest(choice.rest, it, from, reason, choice.also)
                onClose()
            } else back = it
        }
        null -> {
            val isSomethingPaused = choice.rest != Rest.CHOSEN || store.namesOf(choice.also).isNotEmpty()
            ListDialog(
                t("Descansar", "Rest"), onClose,
                confirmButton = {
                    if (old == null) TextButton({ asking = RestQuestion.BACK }, enabled = isSomethingPaused) { Text(t("Elegir cuándo vuelves", "Choose when you come back")) }
                    else TextButton({
                        onClose()
                        back?.let { store.rest(choice.rest, it, from, reason, choice.also, instead = old) }
                    }, enabled = isSomethingPaused && back.let { it != null && it > from }) { Text(t("Guardar", "Save")) }
                },
            ) {
                // For a day that is hard, without having to say when one comes back.
                val day = if (ui.nav.tab == Tab.TODAY) store.shownDay else store.today
                val isMinimum = store.isMinimum(day)
                OptionRow(
                    if (isMinimum) t("Volver al día normal", "Back to a normal day") else t("Día mínimo", "Minimum day"),
                    if (isMinimum) null else relativeDate(day, store.today).replaceFirstChar { it.uppercase() } + t(", solo lo esencial", ", only the essential"),
                ) {
                    store.setMinimum(day, !isMinimum)
                    onClose()
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Hint(t("Lo que quede en pausa no cuenta como fallo, y si lo haces puedes marcarlo.", "What is paused does not count as missed, and if you do it you can mark it."))
                ValueRow(t("Motivo", "Reason"), reason.ifEmpty { t("Ninguno", "None") }) { asking = RestQuestion.REASON }
                ValueRow(t("Desde", "From"), relativeDate(from, store.today)) { asking = RestQuestion.FROM }
                if (old != null) ValueRow(t("Vuelves", "You come back"), back?.let { relativeDate(it, store.today) } ?: t("Elegir", "Choose")) { asking = RestQuestion.BACK }
                ValueRow(t("Se pausa", "Paused"), nameOf(choice.rest)) { asking = RestQuestion.WHAT }
                if (choice.rest != Rest.EVERYTHING) ValueRow(
                    if (choice.rest == Rest.CHOSEN) t("Áreas y etiquetas", "Areas and tags") else t("Y también", "And also"),
                    store.namesOf(choice.also).ifEmpty { t("Nada", "Nothing") },
                ) { asking = RestQuestion.ALSO }
                if (reason.isNotEmpty()) Hint(t("La próxima vez que elijas «$reason» saldrá así.", "The next time you choose “$reason” it will be like this."))
            }
        }
    }
}

private fun nameOf(rest: Rest) = when (rest) {
    Rest.EVERYTHING -> t("Todo", "Everything")
    Rest.CHOSEN -> t("Solo lo que elijas", "Only what you choose")
    else -> t("Todo menos lo esencial", "All but the essential")
}
