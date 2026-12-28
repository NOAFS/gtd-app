// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The password or PIN that is asked for when opening the app. Each device has its own. */
interface StartLock {
    /** Readable from the screens, which follow its changes. */
    val isOn: Boolean

    /** Whether it has only numbers, to show the keys for them. */
    val isNumber: Boolean get() = false

    /** Slow on purpose. */
    suspend fun isRight(password: String): Boolean

    /** Asks for [password] from now on, or for nothing if it is null. False if it could not be. */
    suspend fun change(password: String?): Boolean

    /** What the lock is for here, and what it is not. */
    val whatItDoes: String

    /** How to get in without the password. */
    val ifForgotten: String

    /** What opens the data without the password, to be kept on paper. Null where the data do not depend on it. */
    val recoveryKey: String? get() = null

    /** Null where there is not one. */
    val phone: PhoneLock? get() = null
}

/** The fingerprint or the lock of the phone itself, instead of the password of the app. */
interface PhoneLock {
    val isAllowed: Boolean
    fun allow(on: Boolean)

    /** Shows the question of the system. */
    suspend fun ask(): Boolean
}

const val SHORTEST_PIN = 4

internal fun lockName() = t("Contraseña o PIN al abrir", "Password or PIN on opening")

/** What there is instead of the app until the person says who they are. */
@Composable
fun LockScreen(
    isNumber: Boolean,
    ifForgotten: String,
    /** Seconds that are left, after several mistakes. */
    wait: Int = 0,
    onPhone: (suspend () -> Unit)? = null,
    more: @Composable () -> Unit = {},
    /** Whether it is the right one, and the app opens. */
    onTry: suspend (String) -> Boolean,
) = Centered {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var text by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }
    var isTrying by remember { mutableStateOf(false) }
    var isTold by remember { mutableStateOf(false) }
    fun answer() {
        if (text.isBlank() || isTrying || wait > 0) return
        isTrying = true
        scope.launch {
            // As it was kept: a space at the end would not be seen.
            isWrong = !onTry(text.trim())
            if (isWrong) text = ""
            isTrying = false
        }
    }
    LaunchedEffect(Unit) { if (onPhone != null) onPhone() else focus.requestFocus() }

    Text("Urdimbre", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    OutlinedTextField(
        text,
        {
            text = it
            isWrong = false
        },
        Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(if (isNumber) "PIN" else t("Contraseña o PIN", "Password or PIN")) },
        singleLine = true,
        isError = isWrong,
        supportingText = when {
            wait > 0 -> ({ Text(t("Demasiados intentos. Espera $wait segundos.", "Too many attempts. Wait $wait seconds.")) })
            isWrong -> ({ Text(t("No es esa.", "That is not it.")) })
            else -> null
        },
        shape = MaterialTheme.shapes.medium,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isNumber) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { answer() }),
    )
    Button(::answer, enabled = text.isNotBlank() && !isTrying && wait == 0) { Text(if (isTrying) t("Abriendo…", "Opening…") else t("Abrir", "Open")) }
    if (onPhone != null) TextButton({ scope.launch { onPhone() } }) { Text(t("Usar el bloqueo del teléfono", "Use the lock of the phone")) }
    if (isTold) {
        Text(ifForgotten, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        more()
    } else {
        TextButton({ isTold = true }) { Text(t("La he olvidado", "I have forgotten it")) }
    }
}

/** For the few screens that there are instead of the app. */
@Composable
fun Centered(content: @Composable () -> Unit) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(Modifier.safeDrawingPadding().imePadding(), Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(32.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) { content() }
    }
}

/** Asks for the key that the person has on paper. [onKey] says whether it opens the data. */
@Composable
fun RecoveryDialog(onClose: () -> Unit, onKey: suspend (String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Clave de recuperación", "Recovery key")) },
        text = {
            OutlinedTextField(
                text,
                {
                    text = it
                    isWrong = false
                },
                Modifier.fillMaxWidth(),
                isError = isWrong,
                supportingText = {
                    Text(
                        if (isWrong) t("Esa clave no abre estos datos. Repasa cada letra.", "That key does not open these data. Check each letter.")
                        else t("Son 14 grupos de 4 letras y números. Al entrar se quita la contraseña, y puedes poner otra.", "It has 14 groups of 4 letters and numbers. On opening, the password is taken away, and you can set another."),
                    )
                },
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
        },
        confirmButton = { TextButton({ scope.launch { isWrong = !onKey(text) } }, enabled = text.isNotBlank()) { Text(t("Abrir", "Open")) } },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

private enum class LockWish { NEW, CHANGE, REMOVE, KEY }

@Composable
fun StartLockScreen(ui: Ui) {
    val lock = ui.platform.lock ?: return
    // First who it is, and then what they want.
    var asked by remember { mutableStateOf<LockWish?>(null) }
    var isKnown by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf<String?>(null) }
    val save = ui.platform.rememberFileSaver { saved -> ui.say(if (saved) t("Guardada", "Saved") else t("No se ha podido guardar", "It could not be saved")) }
    fun ask(what: LockWish) {
        isKnown = !lock.isOn
        asked = what
    }
    fun change(password: String?) {
        val wasOn = lock.isOn
        ui.launch {
            if (!lock.change(password)) return@launch ui.say(t("No se ha podido guardar. Sigue como estaba.", "It could not be saved. It is as it was."))
            ui.say(if (password == null) t("Ya no se pide nada al abrir", "Nothing is asked for on opening any more") else t("Se pedirá al abrir la app", "It will be asked for on opening the app"))
            if (password != null && !wasOn) key = lock.recoveryKey
        }
    }

    Page(ui, lockName()) {
        GroupHeader(if (lock.isOn) t("Encendido", "On") else t("Apagado", "Off"), null)
        if (lock.isOn) {
            OptionRow(t("Cambiar", "Change")) { ask(LockWish.CHANGE) }
            OptionRow(t("Quitar", "Take away")) { ask(LockWish.REMOVE) }
            lock.phone?.let { phone ->
                SwitchRow(
                    t("Abrir también con la huella o el bloqueo del teléfono", "Open also with the fingerprint or the lock of the phone"),
                    t("Si olvidas la contraseña o el PIN, podrás entrar así.", "If you forget the password or the PIN, you can get in this way."), phone.isAllowed, phone::allow,
                )
            }
        } else {
            OptionRow(t("Poner una contraseña o un PIN", "Set a password or a PIN"), t("Al menos $SHORTEST_PIN letras o números.", "At least $SHORTEST_PIN letters or numbers.")) { ask(LockWish.NEW) }
        }
        GroupHeader(t("De qué protege", "What it protects from"), null)
        Hint(lock.whatItDoes)
        GroupHeader(t("Si la olvidas", "If you forget it"), null)
        Hint(lock.ifForgotten)
        if (lock.recoveryKey != null) OptionRow(t("Ver la clave de recuperación", "See the recovery key")) { ask(LockWish.KEY) }
    }

    val what = asked
    if (what != null && !isKnown) {
        PresentPassword(
            ui, t("La contraseña o el PIN de ahora", "The present password or PIN"), lock.isNumber, lock::isRight, { asked = null },
            more = {
                lock.phone?.takeIf { it.isAllowed }?.let { phone ->
                    TextButton({ ui.launch { if (phone.ask()) isKnown = true } }) { Text(t("Usar el bloqueo del teléfono", "Use the lock of the phone")) }
                }
            },
        ) { isKnown = true }
    } else when (what) {
        null -> Unit
        LockWish.NEW, LockWish.CHANGE -> AskDialog(
            t("Nueva contraseña o PIN", "New password or PIN"),
            help = t("Al menos $SHORTEST_PIN letras o números. Apúntala antes de seguir.", "At least $SHORTEST_PIN letters or numbers. Write it down before going on."),
            isPassword = true, startsHidden = false, accept = { it.length >= SHORTEST_PIN }, onClose = { asked = null }, onAnswer = ::change,
        )
        LockWish.REMOVE -> LaunchedEffect(Unit) {
            asked = null
            change(null)
        }
        LockWish.KEY -> LaunchedEffect(Unit) {
            asked = null
            key = lock.recoveryKey
        }
    }
    key?.let { text ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(t("Clave de recuperación", "Recovery key")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    Text(
                        t(
                            "Apúntala en papel o guárdala fuera de este ordenador. Abre tus datos aunque olvides la contraseña o el sistema pierda la llave. Quien la tenga y llegue a tus archivos puede leerlos.",
                            "Write it on paper or keep it outside this computer. It opens your data even if you forget the password or the system loses the key. Whoever has it and gets to your files can read them.",
                        ),
                    )
                    SelectionContainer { Text(text.split('-').chunked(4) { it.joinToString("-") }.joinToString("\n"), Modifier.fillMaxWidth(), fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center) }
                    TextButton({ save(t("clave de recuperación de Urdimbre.txt", "recovery key of Urdimbre.txt")) { text.encodeToByteArray() } }) { Text(t("Guardar en un archivo", "Save to a file")) }
                }
            },
            confirmButton = { TextButton({ key = null }) { Text(t("Ya la tengo", "I have it")) } },
        )
    }
}

/**
 * Asks for the password in use before going on: whoever finds the app open must not be able to change it.
 * [more] is for another way of saying who one is.
 */
@Composable
internal fun PresentPassword(
    ui: Ui, title: String, isNumber: Boolean = false, isRight: suspend (String) -> Boolean, onClose: () -> Unit, more: @Composable () -> Unit = {}, onRight: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }
    var isTrying by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun answer() {
        if (text.isBlank() || isTrying) return
        isTrying = true
        ui.launch {
            if (isRight(text.trim())) onRight() else isWrong = true
            isTrying = false
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    text,
                    {
                        text = it
                        isWrong = false
                    },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true, isError = isWrong, shape = MaterialTheme.shapes.medium,
                    supportingText = if (isWrong) ({ Text(t("No es esa.", "That is not it.")) }) else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (isNumber) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { answer() }),
                )
                more()
            }
        },
        confirmButton = { TextButton(::answer, enabled = text.isNotBlank() && !isTrying) { Text(t("Seguir", "Go on")) } },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}
