// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gtd.core.DaysChoice
import gtd.core.Edition
import gtd.sync.Problem
import gtd.sync.isApart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class DaysView(
    /** Whether the app synchronises with a server. */
    val isPossible: Boolean = false,
    val isOn: Boolean = false,
    /** What is in use or, when it is off, the last that was. Null if there was none. */
    val choice: DaysChoice? = null,
    /** Whether the files open with a password of the person, and not with a key that version 0.3.24 showed. */
    val hasPassword: Boolean = false,
    val problem: Problem? = null,
    /** When the last file was written, in milliseconds. Null if none was, or if an older version did it. */
    val written: Long? = null,
)

/** Leaves a file for each day in the server, for other programs. The calls give what went wrong, or null. */
interface DaysControl {
    /** Readable from the screens, which follow its changes. */
    val view: DaysView

    fun suggestPassword(): String
    fun isAcceptable(password: String): Boolean

    /**
     * Turns it on, or changes what is shared, where, for how many days or how it is encrypted. The files open with
     * [password], which the app does not keep, or as until now if it is null.
     */
    suspend fun share(choice: DaysChoice, password: String?): Problem?

    /** Turns it off and deletes the files from the server. */
    suspend fun stop(): Problem?
}

@Composable
fun DaysScreen(ui: Ui) {
    val control = ui.platform.days ?: return
    val view = control.view
    val isOn = view.isOn
    val present = view.choice ?: DaysChoice(folder = Edition.name + t("-días", "-days"))
    // What is not saved yet. It has to survive the lock of the app: one leaves to put the password in the other program.
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    val choice = draft?.let { Json.decodeFromString<DaysChoice>(it) } ?: present
    fun change(new: DaysChoice) {
        draft = if (new == present) null else Json.encodeToString(new)
    }
    val sharing = choice.sharing
    var isAskingPassword by rememberSaveable { mutableStateOf(false) }
    var isChoosing by remember { mutableStateOf(false) }
    var isNaming by remember { mutableStateOf(false) }
    var isCounting by remember { mutableStateOf(false) }
    val server = remember { ServerWork() }
    val isChanged = choice != present
    val share = if (choice.isEncrypted) t("Compartir cifrado", "Share encrypted") else shareText()
    AskBeforeLosing(ui, isChanged && !server.isWorking, isOn, share) { draft = null }

    fun share(password: String?) = server.run(ui) { control.share(choice, password).also { if (it == null) draft = null } }

    fun save() = if (choice.isEncrypted && !(isOn && present.isEncrypted)) isAskingPassword = true else share(null)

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
            t("Con una contraseña que es solo para estos archivos. El otro programa la necesita para leerlos.", "With a password that is only for these files. The other program needs it to read them."),
            choice.isEncrypted,
        ) { change(choice.copy(isEncrypted = it)) }
        if (isOn && present.isEncrypted && choice.isEncrypted && !server.isWorking) OptionRow(
            if (view.hasPassword) t("Cambiar la contraseña", "Change the password") else t("Poner una contraseña", "Set a password"),
            if (view.hasPassword) t("Después, cámbiala también en el otro programa.", "Afterwards, change it in the other program too.")
            else t("Ahora se abren con la clave que creó la app, y sigue valiendo si no cambias nada.", "They now open with the key that the app created, which goes on working if you change nothing."),
        ) { isAskingPassword = true }
        if (!choice.isEncrypted) NotEncrypted(
            t(
                "Estos archivos no van cifrados. Quien administre el servidor o entre en tu cuenta podrá leerlos. El resto de tus datos sigue cifrado.",
                "These files are not encrypted. Whoever runs the server or gets into your account will be able to read them. The rest of your data stays encrypted.",
            ),
        )
        NewBlock()
        val isMoving = isOn && choice.folder != present.folder
        ValueRow(
            t("Carpeta", "Folder"), shownFolder(choice.folder),
            if (isMoving) t("Los archivos irán ahí cuando pulses «${saveChangesText()}», al final de la pantalla.", "The files will go there when you touch “${saveChangesText()}”, at the end of the screen.") else null,
        ) { if (ui.platform.sync == null) isNaming = true else isChoosing = true }
        ValueRow(t("Días que se guardan", "Days that are kept"), "${choice.days}", t("Contando hoy. Los más antiguos se borran del servidor.", "Counting today. Older ones are deleted from the server.")) { isCounting = true }
        GroupHeader(t("Incluir también", "Include as well"), null)
        SwitchRow(t("Lo que anotas con números", "What you note with numbers"), t("Por ejemplo, energía, peso o cantidades.", "For example, energy, weight or quantities."), sharing.withMeasures) { change(choice.copy(sharing = sharing.copy(withMeasures = it))) }
        SwitchRow(t("Las notas al marcar algo", "The notes when marking something"), null, sharing.withNotes) { change(choice.copy(sharing = sharing.copy(withNotes = it))) }
        SwitchRow(t("El motivo de los descansos", "The reason for the rests"), null, sharing.withReasons) { change(choice.copy(sharing = sharing.copy(withReasons = it))) }
        PrivateAreas(ui, sharing.privateAreas) { change(choice.copy(sharing = sharing.copy(privateAreas = it))) }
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
    if (isAskingPassword) PasswordDialog(ui, control, onClose = { isAskingPassword = false }) {
        isAskingPassword = false
        share(it)
    }
    if (isCounting) AskDialog(
        t("Días que se guardan", "Days that are kept"), "${choice.days}", isNumber = true,
        help = t("Entre 2 y 90, contando hoy.", "Between 2 and 90, counting today."),
        accept = { (it.toIntOrNull() ?: 0) in 2..90 }, onClose = { isCounting = false },
    ) { change(choice.copy(days = it.toInt())) }
    val synchronised = ui.platform.sync?.view?.folder.orEmpty()
    ui.platform.sync?.takeIf { isChoosing }?.let { sync ->
        val own = choice.folder.substringAfterLast('/')
        FolderDialog(
            sync, choice.folder, onClose = { isChoosing = false }, own = own, apartFrom = synchronised,
            onWrite = {
                isChoosing = false
                isNaming = true
            },
        ) {
            isChoosing = false
            change(choice.copy(folder = insideOf(it, own)))
        }
    }
    if (isNaming) {
        AskDialog(
            t("Carpeta", "Folder"), choice.folder,
            help = t("Con barras para una dentro de otra, como Documentos/Días. Si no existe, se crea. No puede estar en la de los datos cifrados.", "With slashes for one inside another, such as Documents/Days. If it does not exist, it is created. It cannot be in the one with the encrypted data."),
            accept = { isApart(it, synchronised) && Edition.mayUse(it) },
            onClose = { isNaming = false },
        ) { change(choice.copy(folder = it.trim('/'))) }
    }
}

/** Asks for the password of the files, or suggests one. It is seen while writing, because the other program needs the same one. */
@Composable
private fun PasswordDialog(ui: Ui, control: DaysControl, onClose: () -> Unit, onChoose: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var isOfTheData by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        // Touching outside by mistake would lose what is written.
        onDismissRequest = {},
        title = { Text(t("La contraseña de estos archivos", "The password of these files")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    t(
                        "Escribe una que no uses en otro sitio y ponla igual en el programa que los lee. La app no la guarda. Si la pierdes, pon otra aquí mismo.",
                        "Write one that you do not use anywhere else, and put the same one in the program that reads them. The app does not keep it. If you lose it, set another one here.",
                    ),
                )
                OutlinedTextField(
                    password,
                    {
                        password = it
                        isOfTheData = false
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text(t("Contraseña", "Password")) },
                    isError = isOfTheData,
                    supportingText = {
                        if (isOfTheData) Text(t("Es la de tus datos cifrados. Usa otra: esta la guardará también el otro programa.", "It is the one of your encrypted data. Use another: the other program will keep this one too."))
                        else if (!control.isAcceptable(password)) Text(t("Al menos 12 letras variadas.", "At least 12 varied characters."))
                    },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                FlowRow {
                    TextButton({
                        password = control.suggestPassword()
                        isOfTheData = false
                    }) { Text(t("Sugerir una", "Suggest one")) }
                    if (password.isNotBlank()) TextButton({ ui.platform.copySecret(password.trim()) }) { Text(t("Copiar", "Copy")) }
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    isChecking = true
                    scope.launch {
                        isOfTheData = ui.platform.sync?.isPassword(password) == true
                        isChecking = false
                        if (!isOfTheData) onChoose(password.trim())
                    }
                },
                enabled = control.isAcceptable(password) && !isChecking,
            ) { Text(t("Usar esta", "Use this one")) }
        },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}
