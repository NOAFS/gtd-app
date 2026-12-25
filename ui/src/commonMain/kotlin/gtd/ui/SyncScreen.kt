// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import gtd.sync.Problem
import gtd.sync.SyncException
import gtd.sync.SyncResult
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** One line for Today, only when the person has to do something or it has been failing for days. */
fun syncWarning(view: SyncView, now: Long): String? = when (view.problem) {
    null -> if (view.connecting == null) null else t("Falta un paso para empezar a sincronizar", "One more step to start synchronising")
    Problem.Offline, Problem.ServerBusy -> view.lastSuccess
        ?.takeIf { now - it > 1.days.inWholeMilliseconds }
        ?.let { t("Sin sincronizar desde el ${moment(it)}", "Not synchronised since ${moment(it)}") }
    else -> explain(view.problem)
}

fun explain(problem: Problem): String = when (problem) {
    Problem.Offline -> t("No hay conexión con tu servidor. Se volverá a intentar.", "There is no connection with your server. It will be tried again.")
    Problem.ServerBusy -> t("El servidor está ocupado. Se volverá a intentar.", "The server is busy. It will be tried again.")
    Problem.AccessDenied -> here("El servidor ya no acepta este teléfono. Hay que conectar otra vez.", "The server no longer accepts this phone. Connect again.")
    Problem.ConnectionLost -> here(
        "Este teléfono ha perdido la conexión con tu servidor y ya no sincroniza. Vuelve a conectar. Tus datos siguen aquí.",
        "This phone has lost the connection with your server and no longer synchronises. Connect again. Your data are still here.",
    )
    Problem.NoSpace -> t("No queda espacio en el servidor.", "There is no space left on the server.")
    Problem.NotWebDav -> t("En esa dirección no hay un Nextcloud ni una carpeta WebDAV.", "There is no Nextcloud or WebDAV folder at that address.")
    Problem.NotSecure -> t("La dirección tiene que empezar por https.", "The address has to start with https.")
    Problem.BadCertificate -> here("El certificado del servidor no es de confianza para este teléfono.", "This phone does not trust the server's certificate.")
    is Problem.ServerError -> t("El servidor ha respondido con un error (${problem.code}).", "The server answered with an error (${problem.code}).")
    Problem.WrongPassword -> t("Esa contraseña no abre los datos.", "That password does not open the data.")
    Problem.PasswordChanged -> here("La contraseña de cifrado se cambió en otro teléfono. Escribe la nueva.", "The encryption password was changed on another phone. Enter the new one.")
    Problem.AlreadyCreated -> t("La carpeta ya tiene datos. Conecta otra vez para unirte a ellos.", "The folder already has data. Connect again to join them.")
    Problem.NothingToJoin -> t("La carpeta ya no tiene datos.", "The folder no longer has data.")
    Problem.UpdateNeeded -> here("Otro teléfono tiene una versión más nueva de la app. Actualiza esta.", "Another phone has a newer version of the app. Update this one.")
    is Problem.Damaged -> t(
        "Hay archivos dañados en el servidor (${problem.files}). Lo demás está al día.",
        "Some files on the server are damaged (${problem.files}). The rest is up to date.",
    )
    Problem.MissingChanges -> here("Faltan cambios que otro teléfono aún no ha subido.", "Some changes have not been uploaded by another phone yet.")
    Problem.Moved -> t("Los datos se han llevado a otra carpeta y este aparato no la encuentra. Conecta otra vez y elígela.", "The data were moved to another folder and this device cannot find it. Connect again and choose it.")
    is Problem.PhoneFailed -> here("Algo ha fallado en este teléfono (${problem.what}). Vuelve a intentarlo.", "Something failed on this phone (${problem.what}). Try again.")
    Problem.ServerAltersFiles -> t("El servidor cambia los archivos al guardarlos, y así no se puede usar.", "The server alters the files when saving them, so it cannot be used.")
}

internal fun moment(millis: Long): String {
    val time = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${shortDate(time.date)}, ${time.hour}:${time.minute.toString().padStart(2, '0')}"
}

@Composable
fun SyncScreen(ui: Ui) {
    val control = ui.platform.sync ?: return
    var isReconnecting by remember { mutableStateOf(false) }
    // It may have been left halfway, here or with the app closed.
    LaunchedEffect(Unit) { control.resume() }

    Page(ui, t("Sincronización y copias", "Synchronisation and copies")) {
        val view = control.view
        val connecting = view.connecting
        LaunchedEffect(connecting == null) { if (connecting != null) isReconnecting = false }
        when {
            connecting != null -> Halfway(ui, control, connecting)
            view.place == null || isReconnecting -> {
                val isLost = view.problem == Problem.ConnectionLost
                if (isLost) {
                    Wrong(explain(Problem.ConnectionLost))
                    if (ui.platform.tasks?.view?.isOn == true) Hint(tasksStay())
                }
                Connect(ui, control)
                if (isReconnecting) QuietButton(t("Cancelar", "Cancel")) { isReconnecting = false }
                if (isLost) QuietButton(t("Dejar de sincronizar", "Stop synchronising")) { ui.launch { control.disconnect(leavingTheTasks = true) } }
            }
            else -> Connected(ui, control) { isReconnecting = true }
        }
        if (connecting == null) FileCopies(ui, control)
    }
}

@Composable
private fun Connect(ui: Ui, control: SyncControl) {
    var isOther by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("Urdimbre") }
    var problem by remember { mutableStateOf<Problem?>(null) }
    var isConnecting by remember { mutableStateOf(false) }
    val browser = LocalUriHandler.current

    fun connect() {
        problem = null
        isConnecting = true
        ui.launch {
            try {
                if (isOther) control.connect(address, user, password, folder)
                else control.connectNextcloud(address, browser::openUri)
            } catch (e: SyncException) {
                // Nothing was set up yet, so this is about what was just typed.
                problem = e.problem
            } finally {
                isConnecting = false
            }
        }
    }

    Hint(
        here(
            "Tus teléfonos se ponen de acuerdo a través de una carpeta de tu servidor. Todo sale cifrado: ni el servidor puede leerlo.",
            "Your phones keep in step through a folder on your server. Everything leaves the phone encrypted: not even the server can read it.",
        ),
    )
    Field(if (isOther) t("Dirección de la carpeta WebDAV", "Address of the WebDAV folder") else t("Dirección de tu Nextcloud", "Address of your Nextcloud"), address, KeyboardType.Uri) { address = it }
    if (isOther) {
        Field(t("Usuario", "User"), user) { user = it }
        Field(t("Contraseña del servidor", "Password of the server"), password, KeyboardType.Password) { password = it }
        Field(t("Carpeta", "Folder"), folder) { folder = it }
    }
    problem?.let { Wrong(if (isOther && it == Problem.AccessDenied) t("El servidor no acepta ese usuario y contraseña.", "The server does not accept that user and password.") else explain(it)) }
    if (isConnecting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
    MainButton(t("Conectar", "Connect"), !isConnecting && address.isNotBlank() && (!isOther || user.isNotBlank()), ::connect)
    if (!isConnecting) {
        QuietButton(if (isOther) t("Usar Nextcloud", "Use Nextcloud") else t("Usar otro servidor WebDAV", "Use another WebDAV server")) {
            isOther = !isOther
            problem = null
        }
    }
}

/** From accepting in the browser to entering the password that encrypts. */
@Composable
private fun Halfway(ui: Ui, control: SyncControl, connecting: Connecting) {
    val browser = LocalUriHandler.current
    var isChoosing by remember { mutableStateOf(false) }
    if (connecting.isWaiting) {
        GroupHeader(t("Paso 1 de 2: acepta en el navegador", "Step 1 of 2: accept in the browser"), null)
        Hint(
            t(
                "Entra en tu Nextcloud, acepta la conexión y vuelve aquí. Si la app se cierra mientras tanto, seguirá donde estaba.",
                "Log in to your Nextcloud, accept the connection and come back here. If the app closes meanwhile, it will go on where it was.",
            ),
        )
        connecting.problem?.let { Wrong(explain(it)) }
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        QuietButton(t("Abrir otra vez el navegador", "Open the browser again")) { control.openBrowserAgain(browser::openUri) }
        QuietButton(t("Cancelar", "Cancel"), control::cancelConnecting)
        return
    }
    GroupHeader(t("Paso 2 de 2: carpeta y contraseña de cifrado", "Step 2 of 2: folder and encryption password"), null)
    ValueRow(t("Carpeta", "Folder"), shownFolder(connecting.folder)) { isChoosing = true }
    val problem = connecting.problem
    when {
        problem != null -> {
            Wrong(explain(problem))
            MainButton(t("Reintentar", "Try again")) { ui.launch { control.resume() } }
        }
        connecting.hasData == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        connecting.hasData -> JoinWithPassword(ui, control)
        else -> {
            Hint(t("¿Ya usas la app en otro aparato? Elige la misma carpeta que allí.", "Do you already use the app on another device? Choose the same folder as there."))
            CreatePassword(t("Empezar a sincronizar", "Start synchronising"), control) { control.start(it) }
        }
    }
    QuietButton(t("Cancelar", "Cancel"), control::cancelConnecting)
    if (isChoosing) {
        FolderDialog(control, connecting.folder, { isChoosing = false }) { path ->
            isChoosing = false
            ui.launch { control.chooseFolder(path) }
        }
    }
}

private fun shownFolder(folder: String) = folder.ifEmpty { "/" }.replace("/", " / ").trim()

private fun parentOf(folder: String) = folder.substringBeforeLast('/', "")

/** Where the data end up if [path] is chosen: the app makes a folder of its own. */
private fun insideOf(path: String) = if (path.substringAfterLast('/').equals("Urdimbre", ignoreCase = true)) path else listOf(path, "Urdimbre").filter { it.isNotEmpty() }.joinToString("/")

/** Walks through the folders of the server, from the one that contains [now]. */
@Composable
private fun FolderDialog(control: SyncControl, now: String, onClose: () -> Unit, onChoose: (String) -> Unit) {
    var path by remember { mutableStateOf(parentOf(now)) }
    var attempt by remember { mutableStateOf(0) }
    var folders by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<Problem?>(null) }
    LaunchedEffect(path, attempt) {
        folders = null
        problem = null
        try {
            folders = control.folders(path)
        } catch (e: SyncException) {
            problem = e.problem
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("¿Dónde guardarlo?", "Where to keep it?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(t("Estará en: ", "It will be in: ") + shownFolder(insideOf(path)), color = MaterialTheme.colorScheme.primary)
                if (path.isNotEmpty()) OptionRow(t("↑ Subir un nivel", "↑ Up one level")) { path = parentOf(path) }
                problem?.let {
                    Text(explain(it), color = MaterialTheme.colorScheme.error)
                    TextButton({ attempt++ }) { Text(t("Reintentar", "Try again")) }
                }
                val inside = folders
                if (inside == null && problem == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
                if (inside?.isEmpty() == true) Hint(t("No hay más carpetas dentro.", "There are no more folders inside."))
                for (name in inside.orEmpty()) OptionRow(name) { path = listOf(path, name).filter { it.isNotEmpty() }.joinToString("/") }
            }
        },
        confirmButton = { TextButton({ onChoose(path) }, enabled = folders != null) { Text(t("Elegir esta", "Choose this one")) } },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

@Composable
private fun JoinWithPassword(ui: Ui, control: SyncControl) {
    var password by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Problem?>(null) }
    Hint(
        here(
            "La carpeta ya tiene datos. Escribe la contraseña de cifrado que apuntaste. Lo de este teléfono se sumará a lo que hay.",
            "The folder already has data. Enter the encryption password that you wrote down. What is on this phone will be added to them.",
        ),
    )
    Field(t("Contraseña de cifrado", "Encryption password"), password, KeyboardType.Password) { password = it }
    problem?.let { Wrong(explain(it)) }
    if (isWorking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
    MainButton(here("Unir este teléfono", "Join this phone"), password.isNotBlank() && !isWorking) {
        isWorking = true
        ui.launch {
            problem = control.start(password).problem
            isWorking = false
        }
    }
}

/** Proposes a password and makes sure that it is written down, because nobody can recover it. */
@Composable
private fun CreatePassword(action: String, control: SyncControl, use: suspend (String) -> SyncResult) {
    var isOwn by remember { mutableStateOf(false) }
    var suggested by remember { mutableStateOf(control.suggestPassword()) }
    var own by remember { mutableStateOf("") }
    var isWritten by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Problem?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Hint(
        here(
            "Esta contraseña cifra tus datos. Hará falta para añadir otro teléfono o para recuperarlos si pierdes este.",
            "This password encrypts your data. You will need it to add another phone, or to get them back if you lose this one.",
        ),
    )
    if (isOwn) {
        Field(t("Contraseña de cifrado", "Encryption password"), own, KeyboardType.Password) { own = it }
        if (own.isNotEmpty() && !control.isAcceptable(own)) Hint(t("Muy corta: usa al menos 12 letras variadas.", "Too short: use at least 12 varied characters."))
    } else {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            SelectionContainer { Text(suggested, Modifier.padding(20.dp), style = MaterialTheme.typography.headlineSmall) }
        }
        QuietButton(t("Proponer otra", "Suggest another")) { suggested = control.suggestPassword() }
    }
    QuietButton(if (isOwn) t("Usar una propuesta", "Use a suggested one") else t("Escribir la mía", "Write my own")) { isOwn = !isOwn }
    SwitchRow(
        t("La he apuntado en papel", "I have written it on paper"),
        t("Nadie puede recuperarla, tampoco la app.", "Nobody can recover it, not even the app."),
        isWritten,
    ) { isWritten = it }
    problem?.let { Wrong(explain(it)) }
    if (isWorking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
    val password = if (isOwn) own.trim() else suggested
    MainButton(action, isWritten && !isWorking && control.isAcceptable(password)) {
        isWorking = true
        scope.launch {
            problem = use(password).problem
            isWorking = false
        }
    }
}

@Composable
private fun Connected(ui: Ui, control: SyncControl, onReconnect: () -> Unit) {
    val view = control.view
    var isChanging by remember { mutableStateOf(false) }
    var isEntering by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }
    var isChoosing by remember { mutableStateOf(false) }
    var destination by remember { mutableStateOf<String?>(null) }
    var isMoving by remember { mutableStateOf(false) }
    var isDeletingOld by remember { mutableStateOf(false) }
    /** Why the list of tasks could not be deleted when leaving. */
    var obstacle by remember { mutableStateOf<Problem?>(null) }

    if (isChanging) {
        CreatePassword(t("Cambiar la contraseña", "Change the password"), control) { password ->
            control.changePassword(password).also { if (it.problem == null) isChanging = false }
        }
        Hint(here("Tus otros teléfonos te pedirán la nueva.", "Your other phones will ask for the new one."))
        QuietButton(t("Cancelar", "Cancel")) { isChanging = false }
        return
    }
    Hint(t("Con ", "With ") + view.place)
    Hint(
        when {
            view.running -> t("Sincronizando", "Synchronising")
            view.lastSuccess == null -> t("Todavía no se ha sincronizado", "Not synchronised yet")
            else -> t("Al día: ", "Up to date: ") + moment(view.lastSuccess)
        },
    )
    view.problem?.let { Wrong(explain(it)) }
    when (view.problem) {
        Problem.AccessDenied, Problem.Moved -> MainButton(t("Conectar otra vez", "Connect again"), onClick = onReconnect)
        Problem.PasswordChanged -> MainButton(t("Escribir la nueva contraseña", "Enter the new password")) { isEntering = true }
        else -> MainButton(t("Sincronizar ahora", "Synchronise now"), !view.running && !isMoving) { ui.launch { control.sync() } }
    }
    NewBlock()
    ValueRow(t("Carpeta", "Folder"), shownFolder(view.folder)) { isChoosing = true }
    if (isMoving) {
        Hint(t("Llevando tus datos a la otra carpeta", "Taking your data to the other folder"))
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
    }
    view.oldFolder?.let { old ->
        Hint(
            t(
                "La carpeta anterior, ${shownFolder(old)}, se borrará sola cuando tus otros aparatos hayan pasado a la nueva. Ábrelos con esta versión de la app o una posterior.",
                "The previous folder, ${shownFolder(old)}, will be deleted by itself when your other devices have come to the new one. Open them with this version of the app or a later one.",
            ),
        )
        QuietButton(t("Borrarla ya", "Delete it now")) { isDeletingOld = true }
    }
    OptionRow(t("Cambiar la contraseña de cifrado", "Change the encryption password")) { isChanging = true }
    OptionRow(t("Dejar de sincronizar", "Stop synchronising")) { isLeaving = true }

    if (isChoosing) {
        FolderDialog(control, view.folder, { isChoosing = false }) { path ->
            isChoosing = false
            destination = path
        }
    }
    destination?.let { path ->
        AlertDialog(
            onDismissRequest = { destination = null },
            title = { Text(t("¿Llevar tus datos ahí?", "Take your data there?")) },
            text = {
                Text(
                    t(
                        "Irán a ${shownFolder(insideOf(path))}, con la misma contraseña. Tus otros aparatos cambiarán solos si tienen esta versión de la app o una posterior.",
                        "They will go to ${shownFolder(insideOf(path))}, with the same password. Your other devices will change by themselves if they have this version of the app or a later one.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    destination = null
                    isMoving = true
                    ui.launch {
                        val problem = control.moveTo(path).problem
                        isMoving = false
                        ui.say(
                            when (problem) {
                                null -> t("Tus datos están en la nueva carpeta", "Your data are in the new folder")
                                Problem.AlreadyCreated -> t("Esa carpeta ya tiene otros datos de la app. Elige otra.", "That folder already has other data of the app. Choose another one.")
                                else -> explain(problem)
                            },
                        )
                    }
                }) { Text(t("Llevarlos", "Take them")) }
            },
            dismissButton = { TextButton({ destination = null }) { Text(t("Cancelar", "Cancel")) } },
        )
    }
    if (isDeletingOld) {
        AlertDialog(
            onDismissRequest = { isDeletingOld = false },
            title = { Text(t("¿Borrar la carpeta anterior?", "Delete the previous folder?")) },
            text = {
                Text(
                    t(
                        "Si algún aparato no ha pasado todavía a la nueva, lo hará al abrirlo, sin perder lo que tenga. Para eso quedará en la anterior un aviso cifrado muy pequeño.",
                        "If any device has not come to the new one yet, it will when you open it, without losing what it has. For that, a very small encrypted notice will stay in the previous one.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    isDeletingOld = false
                    ui.launch { control.deleteOldFolder().problem?.let { ui.say(explain(it)) } }
                }) { Text(t("Borrar", "Delete")) }
            },
            dismissButton = { TextButton({ isDeletingOld = false }) { Text(t("Cancelar", "Cancel")) } },
        )
    }
    if (isEntering) {
        AskDialog(t("Nueva contraseña de cifrado", "New encryption password"), isPassword = true, onClose = { isEntering = false }) { password ->
            ui.launch { control.enterNewPassword(password).problem?.let { ui.say(explain(it)) } }
        }
    }
    if (isLeaving) {
        AlertDialog(
            onDismissRequest = { isLeaving = false },
            title = { Text(t("¿Dejar de sincronizar?", "Stop synchronising?")) },
            text = { Text(here("Tus datos se quedan en el teléfono y en la carpeta, sin cambios.", "Your data stay on the phone and in the folder, unchanged.")) },
            confirmButton = {
                TextButton({
                    isLeaving = false
                    ui.launch { obstacle = control.disconnect() }
                }) { Text(t("Dejar de sincronizar", "Stop synchronising")) }
            },
            dismissButton = { TextButton({ isLeaving = false }) { Text(t("Cancelar", "Cancel")) } },
        )
    }
    obstacle?.let { problem ->
        AlertDialog(
            onDismissRequest = { obstacle = null },
            title = { Text(t("No se ha podido borrar lo que hay sin cifrar", "What is there without encryption could not be deleted")) },
            text = { Text("${explain(problem)} ${tasksStay()}") },
            confirmButton = {
                TextButton({
                    obstacle = null
                    ui.launch { control.disconnect(leavingTheTasks = true) }
                }) { Text(t("Dejar de sincronizar igualmente", "Stop synchronising anyway")) }
            },
            dismissButton = { TextButton({ obstacle = null }) { Text(t("Cancelar", "Cancel")) } },
        )
    }
}

private fun tasksStay() = t(
    "La lista «Urdimbre» de Tareas y los archivos del registro para otros programas, si los tenías encendidos, seguirán en tu servidor sin cifrar hasta que los borres allí.",
    "The list “Urdimbre” of Tasks and the files of the record for other programs, if you had them on, will stay in your server without encryption until you delete them there.",
)

@Composable
private fun FileCopies(ui: Ui, control: SyncControl) {
    var isWriting by remember { mutableStateOf(false) }
    var toRead by remember { mutableStateOf<ByteArray?>(null) }
    val save = ui.platform.rememberFileSaver { saved ->
        ui.say(if (saved) t("Copia guardada", "Copy saved") else t("No se ha podido guardar", "It could not be saved"))
    }
    val pick = ui.platform.rememberFilePicker { toRead = it }

    GroupHeader(t("Copia en un archivo", "Copy in a file"), null)
    Hint(t("Una copia cifrada con todo, para guardarla donde quieras.", "An encrypted copy of everything, to keep wherever you want."))
    OptionRow(t("Guardar una copia cifrada", "Save an encrypted copy")) { isWriting = true }
    OptionRow(t("Recuperar una copia", "Restore a copy"), onClick = pick)

    if (isWriting) {
        AskDialog(t("Contraseña para la copia", "Password for the copy"), help = t("Al menos 12 letras variadas. Sin ella, la copia no se puede abrir.", "At least 12 varied characters. Without it, the copy cannot be opened."), isPassword = true, startsHidden = false, accept = control::isAcceptable, onClose = { isWriting = false }) { password ->
            save("urdimbre-${ui.store.today}.urdimbre") { control.writeCopy(password) }
        }
    }
    toRead?.let { bytes ->
        AskDialog(t("Contraseña de la copia", "Password of the copy"), help = t("Se sumará a lo que hay. No se borra nada.", "It will be added to what there is. Nothing is deleted."), isPassword = true, onClose = { toRead = null }) { password ->
            ui.launch {
                val result = control.readCopy(password, bytes)
                ui.say(result.problem?.let(::explain) ?: t("Recuperados ${result.received} cambios", "${result.received} changes restored"))
            }
        }
    }
}

@Composable
private fun Wrong(text: String) =
    Text(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)

@Composable
private fun Field(name: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    val isSecret = type == KeyboardType.Password
    var isShown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange,
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        label = { Text(name) },
        singleLine = true,
        visualTransformation = if (isSecret && !isShown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        trailingIcon = if (!isSecret) null else ({
            TextButton({ isShown = !isShown }) { Text(if (isShown) t("Ocultar", "Hide") else t("Ver", "Show")) }
        }),
        shape = MaterialTheme.shapes.medium,
    )
}
