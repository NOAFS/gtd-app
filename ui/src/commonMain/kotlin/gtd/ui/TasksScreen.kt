// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import gtd.sync.Problem

/** What is shared. Everything, unless the person says otherwise before turning it on. */
data class TasksChoice(
    /** Areas that are not shared. */
    val privateAreas: Set<String> = emptySet(),
    val withRoutines: Boolean = true,
    /** Also what cannot be done yet. */
    val withSetAside: Boolean = true,
    val withNotes: Boolean = true,
)

data class TasksView(
    /** Whether the app synchronises with a Nextcloud. */
    val isPossible: Boolean = false,
    val isOn: Boolean = false,
    val choice: TasksChoice = TasksChoice(),
    val problem: Problem? = null,
)

/** Shows the tasks in Nextcloud, without encryption. The calls give what went wrong, or null. */
interface TasksControl {
    /** Readable from the screens, which follow its changes. */
    val view: TasksView

    /** Turns it on, or changes what is shared. */
    suspend fun share(choice: TasksChoice): Problem?

    /** Turns it off and deletes the list from the server. */
    suspend fun stop(): Problem?
}

@Composable
fun TasksScreen(ui: Ui) {
    val control = ui.platform.tasks ?: return
    val view = control.view
    // What is not saved yet has to survive the lock of the app.
    val saved = view.choice
    var hidden by rememberSaveable(saved) { mutableStateOf(saved.privateAreas) }
    var withRoutines by rememberSaveable(saved) { mutableStateOf(saved.withRoutines) }
    var withSetAside by rememberSaveable(saved) { mutableStateOf(saved.withSetAside) }
    var withNotes by rememberSaveable(saved) { mutableStateOf(saved.withNotes) }
    val choice = TasksChoice(hidden, withRoutines, withSetAside, withNotes)
    val server = remember { ServerWork() }
    val isChanged = choice != saved
    AskBeforeLosing(ui, isChanged && !server.isWorking, view.isOn) {
        hidden = saved.privateAreas
        withRoutines = saved.withRoutines
        withSetAside = saved.withSetAside
        withNotes = saved.withNotes
    }

    Page(ui, t("Tareas en Nextcloud", "Tasks in Nextcloud")) {
        SharingState(view.isOn)
        view.problem?.let { Hint(explain(it)) }
        NewBlock()
        Hint(
            t(
                "Pone tus acciones en una lista de la app Tareas de Nextcloud. Si marcas una allí, se marca aquí. Lo que añadas allí llega a la bandeja. Lo que quieres evitar no sale.",
                "Puts your actions in a list of the Tasks app of Nextcloud. If you tick one there, it is ticked here. What you add there goes to the inbox. What you want to avoid is not shown.",
            ),
        )
        NotEncrypted(
            t(
                "Esta lista no va cifrada. Quien administre el servidor podrá leer el nombre, la fecha, la importancia y el proyecto o área de todo lo que dejes encendido aquí" + (if (withNotes) ", también las notas," else "") + " y marcarlo como hecho. El resto de tus datos sigue cifrado.",
                "This list is not encrypted. Whoever runs the server will be able to read the name, date, importance and project or area of all that you leave on here" + (if (withNotes) ", also the notes," else "") + " and to tick it. The rest of your data stays encrypted.",
            ),
        )
        NewBlock()
        SwitchRow(t("Las rutinas", "Routines"), t("De cada una, solo la próxima vez.", "Only the next time of each one."), withRoutines) { withRoutines = it }
        SwitchRow(
            t("Lo que aún no puedes hacer", "What you cannot do yet"),
            t("Lo que está en espera, en pausa o para más adelante.", "What waits, is paused or is for later."),
            withSetAside,
        ) { withSetAside = it }
        SwitchRow(t("Las notas", "The notes"), null, withNotes) { withNotes = it }
        PrivateAreas(ui, hidden) { hidden = it }
        val takesOut = !saved.privateAreas.containsAll(hidden) || saved.withRoutines && !withRoutines || saved.withSetAside && !withSetAside
        if (view.isOn && takesOut) Hint(
            t(
                "Lo que quites ahora pasa a la papelera de Nextcloud, que se vacía sola en unos 30 días. Puedes vaciarla tú allí.",
                "What you take out now goes to the trash of Nextcloud, which empties itself in about 30 days. You can empty it there.",
            ),
        )
        NewBlock()
        if (server.isWorking) WorkingBar()
        if (!view.isOn) {
            Hint(if (Language.isOnComputer) t("Enciéndelo en un solo aparato. Si ya lo está en tu teléfono, déjalo allí.", "Turn it on in only one device. If it already is on your phone, leave it there.")
                else t("Enciéndelo en un solo aparato, sea teléfono u ordenador.", "Turn it on in only one device, be it a phone or a computer."))
            MainButton(shareText(), !server.isWorking) { server.run(ui) { control.share(choice) } }
        } else {
            if (isChanged) MainButton(saveChangesText(), !server.isWorking) { server.run(ui) { control.share(choice) } }
            if (!server.isWorking) OptionRow(t("Dejar de compartir y borrar la lista", "Stop sharing and delete the list")) { server.run(ui) { control.stop() } }
        }
    }
}
