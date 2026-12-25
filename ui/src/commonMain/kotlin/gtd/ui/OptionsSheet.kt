// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Cadence
import gtd.core.Pending
import gtd.core.Period
import gtd.core.routineFor
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

private enum class Asking { DATE, QUANTITY }

/** The options that appear when holding a row. They only change this occasion. What a rest pauses, [isPaused], needs no postponing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(ui: Ui, pending: Pending, isPaused: Boolean = false, onClose: () -> Unit) {
    val store = ui.store
    val action = pending.action
    val today = store.today
    var asking by remember { mutableStateOf<Asking?>(null) }

    fun postpone(to: LocalDate) {
        val undo = store.postpone(pending, to)
        ui.offerUndo(t("${action.name}, para ", "${action.name}, for ") + relativeDate(to, today), undo)
        onClose()
    }

    when (asking) {
        Asking.DATE -> return DateDialog(null, today.plus(1, DateTimeUnit.DAY), onClose = onClose, onPick = ::postpone)
        Asking.QUANTITY -> return AskDialog(
            t("¿Cuánto has hecho?", "How much did you do?"),
            action.quantity?.let(::number).orEmpty(), isNumber = true, unit = action.unit, onClose = onClose,
        ) { answer ->
            val quantity = readNumber(answer) ?: return@AskDialog
            ui.complete(pending, quantity = quantity, message = "${action.name}: ${amount(quantity, action.unit)}")
        }
        null -> Unit
    }

    // Whole from the start: with large text, half a sheet would hide most options.
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(action.name, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
            Text(
                t("Solo cambia esta vez", "Only changes this time"),
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Moving something that comes back tomorrow anyway makes no sense.
            val isDaily = (action.routineFor(today)?.cadence as? Cadence.Every)
                ?.let { it.n == 1 && it.unit == Period.DAY } ?: false
            if (!isDaily && !isPaused) {
                OptionRow(t("Mañana", "Tomorrow")) { postpone(today.plus(1, DateTimeUnit.DAY)) }
                val toSaturday = 6 - today.dayOfWeek.isoDayNumber
                if (toSaturday > 1) {
                    OptionRow(t("El sábado", "On Saturday")) { postpone(today.plus(toSaturday, DateTimeUnit.DAY)) }
                }
                OptionRow(t("Otra fecha", "Another date")) { asking = Asking.DATE }
            }
            if (action.isRoutine && !isPaused) {
                // Something for several times a week is left as a whole, so it says so.
                val skip = when {
                    (pending.occasion?.times ?: 1) == 1 -> t("Esta vez no", "Not this time")
                    (action.routineFor(today)?.cadence as? Cadence.Quota)?.per == Period.MONTH -> t("Este mes no", "Not this month")
                    else -> t("Esta semana no", "Not this week")
                }
                OptionRow(skip) {
                    ui.offerUndo("${action.name}: ${skip.lowercase()}", store.skip(pending))
                    onClose()
                }
            }
            if (!isPaused) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            for (variant in action.variants?.names.orEmpty()) {
                if (variant == pending.variant) continue
                OptionRow(t("Hacer «$variant»", "Do “$variant”")) {
                    ui.complete(pending, variant, message = t("${action.name} · $variant, hecho", "${action.name} · $variant, done"))
                    onClose()
                }
            }
            if (action.isSpaced(today)) {
                OptionRow(
                    t("Hecho, y volver a empezar", "Done, and start again"),
                    t("Si ya no te acordabas. Los repasos vuelven a ir seguidos.", "If you had forgotten it. The reviews are close together again."),
                ) {
                    ui.complete(pending, startsAgain = true)
                    onClose()
                }
            }
            if (action.quantity != null) {
                OptionRow(t("Hecho, con otra cantidad", "Done, with another amount")) { asking = Asking.QUANTITY }
            }
            if (!isPaused && (store.data.settings.taskOfTheDay || pending.isTaskOfTheDay)) OptionRow(
                if (pending.isTaskOfTheDay) t("Quitar como tarea del día", "Remove as task of the day")
                else t("Elegir como tarea del día", "Choose as task of the day"),
            ) {
                store.chooseTaskOfTheDay(action.takeIf { !pending.isTaskOfTheDay })
                onClose()
            }
            OptionRow(t("Ver detalle", "See details")) {
                onClose()
                ui.nav.open(Route.EditAction(action.id))
            }
        }
    }
}
