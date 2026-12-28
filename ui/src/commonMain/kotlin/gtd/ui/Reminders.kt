// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Direction
import gtd.core.Status
import gtd.core.at
import kotlinx.datetime.LocalTime

/** What this phone needs to remind the person of what has a time. */
interface Reminders {
    /** Asks for permission to notify, if it is missing, and says whether there is. */
    @Composable fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit

    /** Without it they come, but the system may hold them back for a while. */
    val areOnTime: Boolean

    /** Opens the place where the person can let them come on time. */
    fun askToBeOnTime()

    /** What to do if there is no permission. */
    val whenNotAllowed: String
        get() = t("Falta el permiso de notificaciones. Se da en los ajustes de Android.", "The notification permission is missing. It is in the settings of Android.")

    /** What the person has to know while they are on. */
    val limits: String? get() = null
}

/** Whether this will give a reminder some day, unless it is done before. */
private fun AppStore.willRemind(action: Action): Boolean = action.time != null && action.statusAt(today) == Status.ACTIVE && if (action.isRoutine) {
    (action.routine.at(today) ?: action.routine.values.last()).direction != Direction.AVOID
} else {
    action.due.let { it != null && it >= today } && Agenda.isOpen(action, data.records)
}

/**
 * Asks about the reminders as soon as there is something with a time, wherever it comes from: written
 * here, imported or from another device. It is answered once, and Settings has it afterwards.
 */
@Composable
internal fun OfferReminders(ui: Ui) {
    val store = ui.store
    val reminders = ui.platform.reminders ?: return
    val turnOn = rememberTurnOnReminders(ui, reminders)
    if (store.remindsHere != null || ui.hasOfferedReminders) return
    val data = store.data
    val today = store.today
    if (!remember(data, today) { data.actions.values.any(store::willRemind) }) return
    AlertDialog(
        // Touching outside by mistake says nothing, so it asks again when the app is opened again.
        onDismissRequest = { ui.hasOfferedReminders = true },
        title = { Text(t("¿Quieres que te avise?", "Do you want reminders?")) },
        text = {
            Text(
                t(
                    "Tienes algo con hora. Este teléfono puede avisarte cuando llegue. Se cambia en Ajustes, Funciones.",
                    "You have something with a time. This phone can remind you when it comes. You can change it in Settings, Features.",
                ),
            )
        },
        confirmButton = {
            TextButton({
                ui.hasOfferedReminders = true
                turnOn()
            }) { Text(t("Sí, avísame", "Yes, remind me")) }
        },
        dismissButton = { TextButton({ store.remindHere(false) }) { Text(t("No", "No")) } },
    )
}

/** Turns the reminders of this phone on, with permission. */
@Composable
internal fun rememberTurnOnReminders(ui: Ui, reminders: Reminders): () -> Unit = reminders.rememberPermission { isAllowed ->
    ui.store.remindHere(isAllowed)
    if (!isAllowed) ui.say(reminders.whenNotAllowed)
}

@Composable
internal fun ReminderSettings(ui: Ui, reminders: Reminders) {
    val store = ui.store
    val turnOn = rememberTurnOnReminders(ui, reminders)
    SwitchRow(
        here("Avisos en este teléfono", "Reminders on this phone"),
        t("Solo de lo que tenga hora: un aviso a cada hora que le pongas. Si dura varios días, el primero, a la mitad y el último.", "Only for what has a time: one reminder at each time you give it. If it takes several days, on the first one, halfway and on the last one."),
        store.remindsHere == true,
    ) { if (it) turnOn() else store.remindHere(false) }
    if (store.remindsHere == true) reminders.limits?.let { Hint(it) }
    if (store.remindsHere == true && !reminders.areOnTime) {
        Hint(t("Android puede retrasarlos un rato si el teléfono está en reposo.", "Android may hold them back for a while if the phone is idle."))
        QuietButton(t("Permitir la hora exacta", "Allow the exact time")) { reminders.askToBeOnTime() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(
    initial: LocalTime?,
    onClose: () -> Unit,
    title: String = t("Hora", "Time of day"),
    /** Where it starts if there is none yet. */
    suggested: LocalTime = LocalTime(9, 0),
    onPick: (LocalTime?) -> Unit,
) {
    val first = initial ?: suggested
    val state = rememberTimePickerState(first.hour, first.minute, is24Hour = true)
    TimePickerDialog(
        onDismissRequest = onClose,
        title = { Text(title, Modifier.padding(bottom = 16.dp)) },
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
