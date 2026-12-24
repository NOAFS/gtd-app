// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import kotlinx.datetime.LocalDate

private const val MILLIS_PER_DAY = 86_400_000L

/** Chooses a day from [first] to [last]. With [onClear], the date can also be taken away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(
    initial: LocalDate?,
    first: LocalDate? = null,
    last: LocalDate? = null,
    onClose: () -> Unit,
    onClear: (() -> Unit)? = null,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.let { it.toEpochDays() * MILLIS_PER_DAY },
        initialDisplayedMonthMillis = (initial ?: first)?.let { it.toEpochDays() * MILLIS_PER_DAY },
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                (first == null || utcTimeMillis / MILLIS_PER_DAY >= first.toEpochDays()) && (last == null || utcTimeMillis / MILLIS_PER_DAY <= last.toEpochDays())
        },
    )
    val picked = state.selectedDateMillis?.let { LocalDate.fromEpochDays(it / MILLIS_PER_DAY) }
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({
                onClose()
                picked?.let(onPick)
            }, enabled = picked != null) { Text(t("Aceptar", "OK")) }
        },
        dismissButton = {
            if (onClear != null && initial != null) {
                TextButton({
                    onClose()
                    onClear()
                }) { Text(t("Quitar fecha", "Remove date")) }
            }
            TextButton(onClose) { Text(t("Cancelar", "Cancel")) }
        },
    ) { DatePicker(state) }
}
