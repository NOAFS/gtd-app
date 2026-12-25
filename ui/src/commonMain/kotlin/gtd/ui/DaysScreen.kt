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
import gtd.core.DaySharing
import gtd.sync.Problem

data class DaysView(
    /** Whether the app synchronises with a server. */
    val isPossible: Boolean = false,
    /** Null when it is off. */
    val sharing: DaySharing? = null,
    val folder: String? = null,
    val problem: Problem? = null,
)

/** Leaves a file for each day in the server, without encryption. The calls give what went wrong, or null. */
interface DaysControl {
    /** Readable from the screens, which follow its changes. */
    val view: DaysView

    /** Turns it on, or changes what is shared or where. */
    suspend fun share(sharing: DaySharing, folder: String): Problem?

    /** Turns it off and deletes the files from the server. */
    suspend fun stop(): Problem?
}

@Composable
fun DaysScreen(ui: Ui) {
    val control = ui.platform.days ?: return
    val view = control.view
    var sharing by remember(view.sharing) { mutableStateOf(view.sharing ?: DaySharing()) }
    var folder by remember(view.folder) { mutableStateOf(view.folder ?: t("Urdimbre-días", "Urdimbre-days")) }
    var isNaming by remember { mutableStateOf(false) }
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

    Page(ui, t("Registro para otros programas", "Record for other programs")) {
        Hint(
            t(
                "Deja en tu servidor un archivo por día con tus rutinas y cómo quedaron, lo hecho, lo que quieres evitar y la tarea del día, para que lo lea otro programa tuyo. Se guardan los últimos 30 días.",
                "Leaves a file for each day in your server with your routines and how they went, what was done, what you want to avoid and the task of the day, for another program of yours to read. The last 30 days are kept.",
            ),
        )
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(
                t(
                    "Estos archivos no van cifrados. Quien administre el servidor o entre en tu cuenta podrá leerlos. El resto de tus datos sigue cifrado.",
                    "These files are not encrypted. Whoever runs the server or gets into your account will be able to read them. The rest of your data stays encrypted.",
                ),
                Modifier.padding(16.dp),
            )
        }
        NewBlock()
        ValueRow(t("Carpeta", "Folder"), folder) { isNaming = true }
        GroupHeader(t("Incluir también", "Include as well"), null)
        SwitchRow(t("Lo que anotas con números", "What you note with numbers"), t("Por ejemplo, energía, peso o cantidades.", "For example, energy, weight or quantities."), sharing.withMeasures) { sharing = sharing.copy(withMeasures = it) }
        SwitchRow(t("Las notas al marcar algo", "The notes when marking something"), null, sharing.withNotes) { sharing = sharing.copy(withNotes = it) }
        SwitchRow(t("El motivo de los descansos", "The reason for the rests"), null, sharing.withReasons) { sharing = sharing.copy(withReasons = it) }
        val areas = ui.store.data.areas.values.filter { ui.store.data.place(it.parent) == null }.sortedBy { it.order }
        if (areas.isNotEmpty()) {
            GroupHeader(t("Áreas que no se comparten", "Areas that are not shared"), null)
            Choices(areas.map { it.id to it.name }, { it in sharing.privateAreas }) {
                sharing = sharing.copy(privateAreas = if (it in sharing.privateAreas) sharing.privateAreas - it else sharing.privateAreas + it)
            }
        }
        NewBlock()
        view.problem?.let { Hint(explain(it)) }
        if (isWorking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        if (view.sharing == null) {
            Hint(t("Enciéndelo en un solo teléfono.", "Turn it on in only one phone."))
            MainButton(t("Compartir sin cifrar", "Share without encryption"), !isWorking) { run { control.share(sharing, folder) } }
        } else {
            if (sharing != view.sharing || folder != view.folder) {
                MainButton(t("Guardar los cambios", "Save the changes"), !isWorking) { run { control.share(sharing, folder) } }
            }
            if (!isWorking) OptionRow(t("Dejar de compartir y borrar los archivos", "Stop sharing and delete the files")) { run { control.stop() } }
        }
    }
    if (isNaming) {
        val encrypted = ui.platform.sync?.view?.folder.orEmpty().trim('/')
        AskDialog(
            t("Carpeta", "Folder"), folder,
            help = t("Dentro de tus archivos del servidor. No puede ser la de los datos cifrados.", "Inside your files in the server. It cannot be the one with the encrypted data."),
            accept = { it.trim('/').let { path -> path.isNotEmpty() && path.split('/').none { part -> part.trim() in setOf("", ".", "..") } && (encrypted.isEmpty() || "$path/".startsWith("$encrypted/").not()) } },
            onClose = { isNaming = false },
        ) { folder = it.trim('/') }
    }
}
