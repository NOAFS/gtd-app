// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import gtd.core.at
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

private const val MILLIS_PER_DAY = 86_400_000L

/** The options that appear when holding a row. They only change this occasion. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(store: AppStore, pending: Pending, offerUndo: OfferUndo, onClose: () -> Unit) {
    var pickingDate by remember { mutableStateOf(false) }
    val action = pending.action
    val today = store.today

    fun postpone(to: LocalDate) {
        val record = store.postpone(pending, to)
        offerUndo(Texts.postponed(action.name, to)) { store.undo(action.id, setOf(record.id)) }
        onClose()
    }

    if (pickingDate) {
        FutureDateDialog(today, onPick = ::postpone, onClose = onClose)
        return
    }

    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(action.name, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
            Text(
                Texts.ONLY_THIS_TIME,
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Moving something that comes back tomorrow anyway makes no sense.
            val isDaily = (action.routine.at(today)?.cadence as? Cadence.Every)
                ?.let { it.n == 1 && it.unit == Period.DAY } ?: false
            if (!isDaily) {
                OptionRow(Texts.TOMORROW) { postpone(today.plus(1, DateTimeUnit.DAY)) }
                val toSaturday = 6 - today.dayOfWeek.isoDayNumber
                if (toSaturday > 1) OptionRow(Texts.WEEKEND) { postpone(today.plus(toSaturday, DateTimeUnit.DAY)) }
                OptionRow(Texts.OTHER_DATE) { pickingDate = true }
            }
            OptionRow(Texts.NOT_THIS_TIME) {
                val record = store.skip(pending)
                offerUndo(Texts.skipped(action.name)) { store.undo(action.id, setOf(record.id)) }
                onClose()
            }
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            for (variant in action.variants?.names.orEmpty()) {
                if (variant == pending.variant) continue
                OptionRow(Texts.doVariant(variant)) {
                    val record = store.complete(pending, variant)
                    offerUndo(Texts.done("${action.name} · $variant")) { store.undo(action.id, setOf(record.id)) }
                    onClose()
                }
            }
            OptionRow(if (pending.isTaskOfTheDay) Texts.REMOVE_AS_TASK else Texts.CHOOSE_AS_TASK) {
                store.chooseTaskOfTheDay(action.takeIf { !pending.isTaskOfTheDay })
                onClose()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FutureDateDialog(today: LocalDate, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    val state = rememberDatePickerState(
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / MILLIS_PER_DAY > today.toEpochDays()
        },
    )
    val picked = state.selectedDateMillis?.let { LocalDate.fromEpochDays(it / MILLIS_PER_DAY) }
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton({ picked?.let(onPick) }, enabled = picked != null) { Text(Texts.ACCEPT) } },
        dismissButton = { TextButton(onClose) { Text(Texts.CANCEL) } },
    ) { DatePicker(state) }
}
