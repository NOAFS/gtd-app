// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    var hidden by remember(view.privateAreas) { mutableStateOf(view.privateAreas) }
    var withNotes by remember(view.withNotes) { mutableStateOf(view.withNotes) }
    var isWorking by remember { mutableStateOf(false) }
    fun run(work: suspend () -> Problem?) {
        isWorking = true
        ui.launch {
            try {
                work()?.let { ui.say(explain(it)) }
            } finally {
                isWorking = false
            }
        }
    }

    Page(ui, t("Tareas en Nextcloud", "Tasks in Nextcloud")) {
        Hint(
            t(
                "Pone las acciones que puedes hacer ahora en una lista de la app Tareas de Nextcloud. Si marcas una allí, se marca aquí. Lo que añadas allí llega a la bandeja. Las rutinas no salen.",
                "Puts the actions that you can do now in a list of the Tasks app of Nextcloud. If you tick one there, it is ticked here. What you add there goes to the inbox. Routines are not shown.",
            ),
        )
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(
                t(
                    "Esta lista no va cifrada. Quien administre el servidor podrá leer el nombre, la fecha, la importancia y el proyecto o área de esas acciones, y marcarlas como hechas. El resto de tus datos sigue cifrado.",
                    "This list is not encrypted. Whoever runs the server will be able to read the name, date, importance and project or area of those actions, and to tick them. The rest of your data stays encrypted.",
                ),
                Modifier.padding(16.dp),
            )
        }
        val areas = ui.store.data.areas.values.filter { ui.store.data.place(it.parent) == null }.sortedBy { it.order }
        if (areas.isNotEmpty()) {
            GroupHeader(t("Áreas que no se comparten", "Areas that are not shared"), null)
            Choices(areas.map { it.id to it.name }, { it in hidden }) { hidden = if (it in hidden) hidden - it else hidden + it }
            if (view.isOn && !view.privateAreas.containsAll(hidden)) Hint(
                t(
                    "Lo que quites ahora pasa a la papelera de Nextcloud, que se vacía sola en unos 30 días. Puedes vaciarla tú allí.",
                    "What you take out now goes to the trash of Nextcloud, which empties itself in about 30 days. You can empty it there.",
                ),
            )
        }
        NewBlock()
        SwitchRow(t("Incluir las notas", "Include the notes"), t("También sin cifrar.", "Also without encryption."), withNotes) { withNotes = it }
        view.problem?.let { Hint(explain(it)) }
        if (isWorking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        if (!view.isOn) {
            Hint(t("Enciéndelo en un solo teléfono.", "Turn it on in only one phone."))
            MainButton(t("Compartir sin cifrar", "Share without encryption"), !isWorking) { run { control.share(hidden, withNotes) } }
        } else {
            val isChanged = hidden != view.privateAreas || withNotes != view.withNotes
            if (isChanged) MainButton(t("Guardar los cambios", "Save the changes"), !isWorking) { run { control.share(hidden, withNotes) } }
            if (!isWorking) OptionRow(t("Dejar de compartir y borrar la lista", "Stop sharing and delete the list")) { run { control.stop() } }
        }
    }
}
