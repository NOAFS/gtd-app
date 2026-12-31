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
import gtd.core.Edition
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

    /** Null where there is nothing to choose. */
    val choices: LockChoices? get() = null

    /** Null where there is not one. */
    val phone: PhoneLock? get() = null
}

/** What the person decides about how their data are opened, where these depend on the password. */
interface LockChoices {
    /** Whether the password is enough, or it also takes the key that the system keeps. */
    val isPasswordAlone: Boolean

    /** False if asking for the key of the system changes nothing here. */
    val canBeAlone: Boolean

    /** Who keeps the other key, to name it. */
    val system: String

    /** Whoever copies the data could try passwords without limit. */
    fun isEnoughAlone(password: String): Boolean

    /** False if it could not be. */
    suspend fun leaveAlone(yes: Boolean, password: String): Boolean

    /** Whether there is a [StartLock.recoveryKey]. */
    val hasRecovery: Boolean

    /**
     * [password] is the present one, or null if there is none. Without a recovery key, the one that was
     * written on paper opens nothing any more. For that the app may close the data and open them again, and it says itself how it went.
     */
    suspend fun allowRecovery(yes: Boolean, password: String?): Boolean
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

    Text(Edition.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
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

private enum class LockWish { NEW, CHANGE, REMOVE, KEY, ALONE, WITH_SYSTEM, RECOVERY, NO_RECOVERY }

@Composable
fun StartLockScreen(ui: Ui) {
    val lock = ui.platform.lock ?: return
    val choices = lock.choices
    // What it means, before anything is asked for.
    var explained by remember { mutableStateOf<LockWish?>(null) }
    // First who it is, and then what they want.
    var asked by remember { mutableStateOf<LockWish?>(null) }
    var typed by remember { mutableStateOf<String?>(null) }
    var isKnown by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf<String?>(null) }
    val save = ui.platform.rememberFileSaver { saved -> ui.say(if (saved) t("Guardada", "Saved") else t("No se ha podido guardar", "It could not be saved")) }
    fun ask(what: LockWish) {
        isKnown = !lock.isOn
        typed = null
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

    fun choose(done: String?, change: suspend (LockChoices) -> Boolean) {
        ui.launch {
            if (!change(choices ?: return@launch)) ui.say(t("No se ha podido guardar. Sigue como estaba.", "It could not be saved. It is as it was."))
            else done?.let(ui::say)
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
        if (choices != null) {
            GroupHeader(t("Cómo se abren tus datos", "How your data are opened"), null)
            if (lock.isOn && choices.canBeAlone) SwitchRow(
                t("Pedir también la llave del sistema", "Ask also for the key of the system"),
                if (choices.isPasswordAlone) t("Apagado: basta con la contraseña.", "Off: the password is enough.")
                else t("Hacen falta la contraseña y la llave que guarda ${choices.system}.", "It takes the password and the key that is kept by ${choices.system}."),
                !choices.isPasswordAlone,
            ) { explained = if (it) LockWish.WITH_SYSTEM else LockWish.ALONE }
            SwitchRow(
                t("Tener una clave de recuperación", "Have a recovery key"),
                if (choices.hasRecovery) t("Abre tus datos ella sola. Guárdala en papel.", "It opens your data by itself. Keep it on paper.")
                else t("Apagado: ningún papel abre tus datos.", "Off: no paper opens your data."),
                choices.hasRecovery,
            ) { explained = if (it) LockWish.RECOVERY else LockWish.NO_RECOVERY }
        }
    }

    explained?.let { wish ->
        val (title, text, action) = explanation(wish, lock)
        ConfirmDialog(title, text, action, { explained = null }) { ask(wish) }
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
        ) {
            typed = it
            isKnown = true
        }
    } else when (what) {
        null -> Unit
        LockWish.NEW, LockWish.CHANGE -> if (choices?.isPasswordAlone == true) LongPassword(choices, { asked = null }, ::change) else AskDialog(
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
        LockWish.ALONE -> {
            fun leave(password: String) = choose(t("Desde ahora basta con la contraseña", "From now on the password is enough")) { it.leaveAlone(true, password) }
            val present = typed.orEmpty()
            if (choices?.isEnoughAlone(present) == false) LongPassword(choices, { asked = null }, ::leave)
            else LaunchedEffect(Unit) {
                asked = null
                leave(present)
            }
        }
        LockWish.WITH_SYSTEM -> LaunchedEffect(Unit) {
            asked = null
            val present = typed.orEmpty()
            choose(t("Hacen falta la contraseña y la llave del sistema", "It takes the password and the key of the system")) { it.leaveAlone(false, present) }
        }
        LockWish.RECOVERY -> LaunchedEffect(Unit) {
            asked = null
            val present = typed
            choose(null) { all -> all.allowRecovery(true, present).also { if (it) key = lock.recoveryKey } }
        }
        LockWish.NO_RECOVERY -> LaunchedEffect(Unit) {
            asked = null
            val present = typed
            choose(null) { it.allowRecovery(false, present) }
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

/** Its title, what is lost with it and its button. */
private fun explanation(wish: LockWish, lock: StartLock): Triple<String, String, String> {
    val hasRecovery = lock.choices?.hasRecovery == true
    val system = lock.choices?.system.orEmpty()
    return when (wish) {
        LockWish.ALONE -> Triple(
            t("¿Que baste con la contraseña?", "Should the password be enough?"),
            t(
                "Tus datos se abrirán aunque $system pierda su llave, también si copias la carpeta a otro ordenador.\n\nPierdes una protección: quien copie tu disco podrá probar contraseñas sin límite. Por eso hace falta una larga, de al menos 12 letras variadas. Un PIN no vale.",
                "Your data will open even if the key kept by $system is lost, also if you copy the folder to another computer.\n\nYou lose a protection: whoever copies your disk will be able to try passwords without limit. That is why it has to be a long one, of at least 12 varied characters. A PIN is not enough.",
            ),
            t("Seguir", "Go on"),
        )
        LockWish.WITH_SYSTEM -> Triple(
            t("¿Pedir también la llave del sistema?", "Ask also for the key of the system?"),
            t("Quien copie tu disco no podrá abrir los datos ni probando contraseñas.\n\nA cambio, la contraseña sola ya no los abrirá en otro ordenador, ni aquí si $system pierde su llave. ", "Whoever copies your disk will not be able to open the data, not even by trying passwords.\n\nIn exchange, the password by itself will not open them on another computer, nor here if the key kept by $system is lost. ") +
                if (hasRecovery) t("En esos casos entrarás con la clave de recuperación.", "In those cases you will get in with the recovery key.")
                else t("Como no tienes clave de recuperación, en esos casos solo podrás empezar de nuevo.", "As you have no recovery key, in those cases you will only be able to start again."),
            t("Seguir", "Go on"),
        )
        LockWish.NO_RECOVERY -> Triple(
            t("¿Quitar la clave de recuperación?", "Take the recovery key away?"),
            (if (lock.isOn) t("Si olvidas la contraseña", "If you forget the password") else t("Si $system pierde la llave de tus datos", "If the key of your data kept by $system is lost")) +
                t(
                    ", solo podrás empezar de nuevo. Si sincronizas, todo vuelve al conectar otra vez. Si no, pierdes lo que no tengas en una copia.\n\nLa clave que apuntaras dejará de servir: tus datos se vuelven a cifrar con otra llave. Urdimbre los cierra un momento y los abre otra vez.",
                    ", you will only be able to start again. If you synchronise, everything comes back on connecting again. If not, you lose what you do not have in a copy.\n\nThe key that you may have written down will stop working: your data are encrypted again with another one. Urdimbre closes them for a moment and opens them again.",
                ),
            t("Quitarla", "Take it away"),
        )
        else -> Triple(
            t("¿Tener una clave de recuperación?", "Have a recovery key?"),
            t(
                "Abre tus datos aunque olvides la contraseña o el sistema pierda la llave.\n\nQuien la encuentre y llegue a tus archivos podrá leerlos sin la contraseña. Guárdala en papel, lejos de este ordenador.",
                "It opens your data even if you forget the password or the system loses the key.\n\nWhoever finds it and gets to your files will be able to read them without the password. Keep it on paper, away from this computer.",
            ),
            t("Seguir", "Go on"),
        )
    }
}

/** For when nothing else protects the data. */
@Composable
private fun LongPassword(choices: LockChoices, onClose: () -> Unit, onAnswer: (String) -> Unit) = AskDialog(
    t("Nueva contraseña", "New password"),
    help = t("Al menos 12 letras variadas: mejor varias palabras. Apúntala antes de seguir.", "At least 12 varied characters: several words are better. Write it down before going on."),
    isPassword = true, startsHidden = false, accept = choices::isEnoughAlone, onClose = onClose, onAnswer = onAnswer,
)

/**
 * Asks for the password in use before going on: whoever finds the app open must not be able to change it.
 * [more] is for another way of saying who one is.
 */
@Composable
internal fun PresentPassword(
    ui: Ui, title: String, isNumber: Boolean = false, isRight: suspend (String) -> Boolean, onClose: () -> Unit, more: @Composable () -> Unit = {}, onRight: (String) -> Unit,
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
            if (isRight(text.trim())) onRight(text.trim()) else isWrong = true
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
