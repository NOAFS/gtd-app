// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.sync.Problem

// What the screens that leave something in the server for other programs have in common.

/** Whether the server is being asked for something, and how to ask it. */
internal class ServerWork {
    var isWorking by mutableStateOf(false)
        private set

    /** Says what went wrong, if anything did. */
    fun run(ui: Ui, work: suspend () -> Problem?) {
        isWorking = true
        ui.launch {
            try {
                work()?.let { ui.say(explain(it)) }
            } finally {
                isWorking = false
            }
        }
    }
}

/** Whether it is on, before anything else of the screen. [details] is what is known when it is. */
@Composable
internal fun SharingState(isOn: Boolean, details: String? = null, share: String = shareText()) {
    GroupHeader(if (isOn) t("Encendido", "On") else t("Apagado", "Off"), null)
    if (isOn) details?.let { Hint(it) }
    else Hint(t("Todavía no se comparte nada. Para encenderlo, elige abajo y pulsa «$share».", "Nothing is shared yet. To turn it on, choose below and touch “$share”."))
}

internal fun shareText() = t("Compartir sin cifrar", "Share without encryption")

internal fun saveChangesText() = t("Guardar los cambios", "Save the changes")

/** Whoever goes back with what is shared changed, but not saved, is asked first. */
@Composable
internal fun AskBeforeLosing(ui: Ui, isChanged: Boolean, isOn: Boolean, share: String = shareText(), onLeave: () -> Unit = {}) =
    if (isOn) AskBeforeLosing(ui, isChanged, saveChangesText(), onLeave)
    else AskBeforeLosing(
        ui, isChanged, t("Sigue apagado", "It is still off"),
        t("No se comparte nada hasta que pulses «$share», al final de la pantalla.", "Nothing is shared until you touch “$share”, at the end of the screen."), onLeave,
    )

/** Who will be able to read it. It stands out, because it is the price of turning this on. */
@Composable
internal fun NotEncrypted(text: String) = Surface(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer,
) { Text(text, Modifier.padding(16.dp)) }

/** Chooses the outermost areas that are kept out. Nothing appears if there are no areas. */
@Composable
internal fun PrivateAreas(ui: Ui, chosen: Set<String>, onChange: (Set<String>) -> Unit) {
    val data = ui.store.data
    val areas = data.areas.values.filter { data.place(it.parent) == null }.sortedBy { it.order }
    if (areas.isEmpty()) return
    GroupHeader(t("Áreas que no se comparten", "Areas that are not shared"), null)
    Choices(areas.map { it.id to it.name }, { it in chosen }) { onChange(if (it in chosen) chosen - it else chosen + it) }
}
