// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import gtd.sync.Problem

data class TasksView(
    /** Whether the app synchronises with a Nextcloud. */
    val isPossible: Boolean = false,
    val isOn: Boolean = false,
    /** Areas that are not shared. */
    val privateAreas: Set<String> = emptySet(),
    val withNotes: Boolean = false,
    val problem: Problem? = null,
)

/** Shows the tasks in Nextcloud, without encryption. The calls give what went wrong, or null. */
interface TasksControl {
    /** Readable from the screens, which follow its changes. */
    val view: TasksView

    /** Turns it on, or changes what is shared. */
    suspend fun share(privateAreas: Set<String>, withNotes: Boolean): Problem?

    /** Turns it off and deletes the list from the server. */
    suspend fun stop(): Problem?
}

@Composable
fun TasksScreen(ui: Ui) {
    val control = ui.platform.tasks ?: return
    val view = control.view
    // What is not saved yet has to survive the lock of the app.
    var hidden by rememberSaveable(view.privateAreas) { mutableStateOf(view.privateAreas) }
    var withNotes by rememberSaveable(view.withNotes) { mutableStateOf(view.withNotes) }
    val server = remember { ServerWork() }
    val isChanged = hidden != view.privateAreas || withNotes != view.withNotes
    AskBeforeLosing(ui, isChanged && !server.isWorking, view.isOn) {
        hidden = view.privateAreas
        withNotes = view.withNotes
    }

    Page(ui, t("Tareas en Nextcloud", "Tasks in Nextcloud")) {
        SharingState(view.isOn)
        view.problem?.let { Hint(explain(it)) }
        NewBlock()
        Hint(
            t(
                "Pone las acciones que puedes hacer ahora en una lista de la app Tareas de Nextcloud. Si marcas una allí, se marca aquí. Lo que añadas allí llega a la bandeja. Las rutinas no salen.",
                "Puts the actions that you can do now in a list of the Tasks app of Nextcloud. If you tick one there, it is ticked here. What you add there goes to the inbox. Routines are not shown.",
            ),
        )
        NotEncrypted(
            t(
                "Esta lista no va cifrada. Quien administre el servidor podrá leer el nombre, la fecha, la importancia y el proyecto o área de esas acciones, y marcarlas como hechas. El resto de tus datos sigue cifrado.",
                "This list is not encrypted. Whoever runs the server will be able to read the name, date, importance and project or area of those actions, and to tick them. The rest of your data stays encrypted.",
            ),
        )
        PrivateAreas(ui, hidden) { hidden = it }
        if (view.isOn && !view.privateAreas.containsAll(hidden)) Hint(
            t(
                "Lo que quites ahora pasa a la papelera de Nextcloud, que se vacía sola en unos 30 días. Puedes vaciarla tú allí.",
                "What you take out now goes to the trash of Nextcloud, which empties itself in about 30 days. You can empty it there.",
            ),
        )
        NewBlock()
        SwitchRow(t("Incluir las notas", "Include the notes"), t("También sin cifrar.", "Also without encryption."), withNotes) { withNotes = it }
        if (server.isWorking) WorkingBar()
        if (!view.isOn) {
            Hint(if (Language.isOnComputer) t("Enciéndelo en un solo aparato. Si ya lo está en tu teléfono, déjalo allí.", "Turn it on in only one device. If it already is on your phone, leave it there.")
                else t("Enciéndelo en un solo aparato, sea teléfono u ordenador.", "Turn it on in only one device, be it a phone or a computer."))
            MainButton(shareText(), !server.isWorking) { server.run(ui) { control.share(hidden, withNotes) } }
        } else {
            if (isChanged) MainButton(saveChangesText(), !server.isWorking) { server.run(ui) { control.share(hidden, withNotes) } }
            if (!server.isWorking) OptionRow(t("Dejar de compartir y borrar la lista", "Stop sharing and delete the list")) { server.run(ui) { control.stop() } }
        }
    }
}
