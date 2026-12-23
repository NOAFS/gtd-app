// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalTime

/** What this phone needs to remind the person of what has a time. */
interface Reminders {
    /** Asks for permission to notify, if it is missing, and says whether there is. */
    @Composable fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit

    /** Without it they come, but the system may hold them back for a while. */
    val areOnTime: Boolean

    /** Opens the place where the person can let them come on time. */
    fun askToBeOnTime()
}

/** Turns the reminders of this phone on, with permission. */
@Composable
internal fun rememberTurnOnReminders(ui: Ui, reminders: Reminders): () -> Unit = reminders.rememberPermission { isAllowed ->
    ui.store.remindHere(isAllowed)
    if (!isAllowed) ui.say(t("Falta el permiso de notificaciones. Se da en los ajustes de Android.", "The notification permission is missing. It is in the settings of Android."))
}

@Composable
internal fun ReminderSettings(ui: Ui, reminders: Reminders) {
    val store = ui.store
    val turnOn = rememberTurnOnReminders(ui, reminders)
    SwitchRow(
        t("Avisos en este teléfono", "Reminders on this phone"),
        t("Solo de lo que tenga una hora puesta. Un aviso y nada más: no insisten.", "Only for what has a time. One reminder and no more: they do not insist."),
        store.remindsHere == true,
    ) { if (it) turnOn() else store.remindHere(false) }
    if (store.remindsHere == true && !reminders.areOnTime) {
        Hint(t("Android puede retrasarlos un rato si el teléfono está en reposo.", "Android may hold them back for a while if the phone is idle."))
        QuietButton(t("Permitir la hora exacta", "Allow the exact time")) { reminders.askToBeOnTime() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: LocalTime?, onClose: () -> Unit, onPick: (LocalTime?) -> Unit) {
    val state = rememberTimePickerState(initial?.hour ?: 9, initial?.minute ?: 0, is24Hour = true)
    TimePickerDialog(
        onDismissRequest = onClose,
        title = { Text(t("Hora", "Time of day"), Modifier.padding(bottom = 16.dp)) },
        confirmButton = {
            TextButton({
                onClose()
                onPick(LocalTime(state.hour, state.minute))
            }) { Text(t("Aceptar", "OK")) }
        },
        dismissButton = {
            if (initial != null) {
                TextButton({
                    onClose()
                    onPick(null)
                }) { Text(t("Quitar", "Remove")) }
            }
            TextButton(onClose) { Text(t("Cancelar", "Cancel")) }
        },
    ) { TimePicker(state) }
}
