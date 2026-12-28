// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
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
    /** When the last file was written, in milliseconds. Null if none was, or if an older version did it. */
    val written: Long? = null,
    /** How many days are there, with today. */
    val days: Int = 8,
    val isEncrypted: Boolean = false,
)

/** How the files of the days are encrypted. */
sealed interface DaysEncryption {
    data object None : DaysEncryption

    /** With the key that they already have. */
    data object SameKey : DaysEncryption

    /** The app does not keep [key]: only what is needed to encrypt for it. */
    data class NewKey(val key: String) : DaysEncryption
}

/** Leaves a file for each day in the server, for other programs. The calls give what went wrong, or null. */
interface DaysControl {
    /** Readable from the screens, which follow its changes. */
    val view: DaysView

    /** A key that is not used until it is given to [share]. */
    suspend fun newKey(): String

    /** Turns it on, or changes what is shared, where, for how many days or how it is encrypted. */
    suspend fun share(sharing: DaySharing, folder: String, days: Int, encryption: DaysEncryption): Problem?

    /** Turns it off and deletes the files from the server. */
    suspend fun stop(): Problem?
}

@Composable
fun DaysScreen(ui: Ui) {
    val control = ui.platform.days ?: return
    val view = control.view
    var sharing by remember(view.sharing) { mutableStateOf(view.sharing ?: DaySharing()) }
    var folder by remember(view.folder) { mutableStateOf(view.folder ?: t("Urdimbre-días", "Urdimbre-days")) }
    var days by remember(view.days) { mutableStateOf(view.days) }
    // Whoever turns it on for the first time begins with the safest.
    var isEncrypted by remember(view.sharing == null, view.isEncrypted) { mutableStateOf(view.isEncrypted || view.sharing == null) }
    // If something fails, the next time it is the same: the person has already kept it.
    var newKey by remember(view.isEncrypted) { mutableStateOf<String?>(null) }
    var isShowingKey by remember { mutableStateOf(false) }
    var isCounting by remember { mutableStateOf(false) }
    var isNaming by remember { mutableStateOf(false) }
    val server = remember { ServerWork() }
    val isOn = view.sharing != null
    val isChanged = sharing != (view.sharing ?: DaySharing()) || folder != (view.folder ?: t("Urdimbre-días", "Urdimbre-days")) ||
        days != view.days || isEncrypted != (view.isEncrypted || !isOn)
    val share = if (isEncrypted) t("Compartir cifrado", "Share encrypted") else shareText()
    AskBeforeLosing(ui, isChanged && !server.isWorking, isOn, share)

    fun askForKey() = server.run(ui) {
        if (newKey == null) newKey = control.newKey()
        isShowingKey = true
        null
    }

    fun save() = when {
        !isEncrypted -> server.run(ui) { control.share(sharing, folder, days, DaysEncryption.None) }
        view.isEncrypted -> server.run(ui) { control.share(sharing, folder, days, DaysEncryption.SameKey) }
        else -> askForKey()
    }

    Page(ui, t("Registro para otros programas", "Record for other programs")) {
        SharingState(isOn, view.written?.let { t("Último archivo escrito: ${moment(it)}", "Last file written: ${moment(it)}") }, share)
        view.problem?.let { Hint(explain(it)) }
        NewBlock()
        Hint(
            t(
                "Deja en tu servidor un archivo por día con tus rutinas y cómo quedaron, lo hecho, lo que quieres evitar y la tarea del día, para que lo lea otro programa tuyo.",
                "Leaves a file for each day in your server with your routines and how they went, what was done, what you want to avoid and the task of the day, for another program of yours to read.",
            ),
        )
        NewBlock()
        SwitchRow(
            t("Cifrar los archivos", "Encrypt the files"),
            t("Con una clave que es solo para estos archivos y no abre nada más. El otro programa la necesita para leerlos.", "With a key that is only for these files and opens nothing else. The other program needs it to read them."),
            isEncrypted,
        ) { isEncrypted = it }
        if (view.isEncrypted && isEncrypted && !server.isWorking) OptionRow(
            t("Crear otra clave", "Create another key"),
            t("Si has perdido la que tenías o alguien la ha visto.", "If you have lost the one you had, or someone has seen it."),
        ) {
            newKey = null
            askForKey()
        }
        if (!isEncrypted) NotEncrypted(
            t(
                "Estos archivos no van cifrados. Quien administre el servidor o entre en tu cuenta podrá leerlos. El resto de tus datos sigue cifrado.",
                "These files are not encrypted. Whoever runs the server or gets into your account will be able to read them. The rest of your data stays encrypted.",
            ),
        )
        NewBlock()
        ValueRow(t("Carpeta", "Folder"), folder) { isNaming = true }
        ValueRow(t("Días que se guardan", "Days that are kept"), "$days", t("Contando hoy. Los más antiguos se borran del servidor.", "Counting today. Older ones are deleted from the server.")) { isCounting = true }
        GroupHeader(t("Incluir también", "Include as well"), null)
        SwitchRow(t("Lo que anotas con números", "What you note with numbers"), t("Por ejemplo, energía, peso o cantidades.", "For example, energy, weight or quantities."), sharing.withMeasures) { sharing = sharing.copy(withMeasures = it) }
        SwitchRow(t("Las notas al marcar algo", "The notes when marking something"), null, sharing.withNotes) { sharing = sharing.copy(withNotes = it) }
        SwitchRow(t("El motivo de los descansos", "The reason for the rests"), null, sharing.withReasons) { sharing = sharing.copy(withReasons = it) }
        PrivateAreas(ui, sharing.privateAreas) { sharing = sharing.copy(privateAreas = it) }
        NewBlock()
        if (server.isWorking) WorkingBar()
        if (!isOn) {
            Hint(t("Enciéndelo en un solo teléfono.", "Turn it on in only one phone."))
            MainButton(share, !server.isWorking) { save() }
        } else {
            if (isChanged) MainButton(saveChangesText(), !server.isWorking) { save() }
            if (!server.isWorking) OptionRow(t("Dejar de compartir y borrar los archivos", "Stop sharing and delete the files")) { server.run(ui) { control.stop() } }
        }
    }
    newKey?.takeIf { isShowingKey }?.let { key ->
        KeyDialog(ui, key, onClose = { isShowingKey = false }) { server.run(ui) { control.share(sharing, folder, days, DaysEncryption.NewKey(key)) } }
    }
    if (isCounting) AskDialog(
        t("Días que se guardan", "Days that are kept"), "$days", isNumber = true,
        help = t("Entre 2 y 90, contando hoy.", "Between 2 and 90, counting today."),
        accept = { (it.toIntOrNull() ?: 0) in 2..90 }, onClose = { isCounting = false },
    ) { days = it.toInt() }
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

/** The only time that [key] is seen. Nothing changes until the person says that it is kept. */
@Composable
private fun KeyDialog(ui: Ui, key: String, onClose: () -> Unit, onKept: () -> Unit) = AlertDialog(
    // Touching outside by mistake would lose it.
    onDismissRequest = {},
    title = { Text(t("La clave de estos archivos", "The key of these files")) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                t(
                    "Ponla en el programa que los lee. La app no la guarda y no podrá volver a enseñarla. Si la pierdes, crea otra aquí mismo.",
                    "Put it in the program that reads them. The app does not keep it and will not be able to show it again. If you lose it, create another one here.",
                ),
            )
            SelectionContainer { Text(key, fontFamily = FontFamily.Monospace) }
            TextButton({ ui.platform.copySecret(key) }) { Text(t("Copiar la clave", "Copy the key")) }
        }
    },
    confirmButton = {
        TextButton({
            onClose()
            onKept()
        }) { Text(t("Ya la he guardado", "I have kept it")) }
    },
    dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
)
