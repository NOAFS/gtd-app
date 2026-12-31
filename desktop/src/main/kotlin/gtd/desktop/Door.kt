// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import gtd.ui.Centered
import gtd.ui.ConfirmDialog
import gtd.ui.LockScreen
import gtd.ui.MainButton
import gtd.ui.Notice
import gtd.ui.RecoveryDialog
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Asks { PASSWORD, /** The system does not give its part of the key. */ LOST_KEY }

/** What there is while the data cannot be opened. [onKey] gets what opens them, and [onAgain] tries from the beginning. */
@Composable
fun Door(asks: Asks, door: DataKey, home: Home, onKey: suspend (ByteArray) -> Unit, onAgain: () -> Unit) {
    var isLost by remember(asks) { mutableStateOf(asks == Asks.LOST_KEY) }
    if (!isLost) {
        return LockScreen(
            isNumber = false,
            if (!door.hasPaper) t(
                "Nadie puede recuperarla, y quitaste la clave de recuperación. Puedes empezar de nuevo y conectar otra vez con tu servidor.",
                "Nobody can recover it, and you took away the recovery key. You can start again and connect again with your server.",
            ) else t(
                "Nadie puede recuperarla. Hay dos caminos: la clave de recuperación, si la guardaste, o empezar de nuevo y conectar otra vez con tu servidor.",
                "Nobody can recover it. There are two ways: the recovery key, if you kept it, or starting again and connecting again with your server.",
            ),
            more = { WaysOut(door, home, onKey, onAgain) },
        ) { password ->
            try {
                val key = withContext(Dispatchers.IO) { door.open(password) }
                key?.let { onKey(it) }
                key != null
            } catch (_: KeyLost) {
                isLost = true
                false
            }
        }
    }
    Centered {
        Text(t("Falta la llave de tus datos", "The key of your data is missing"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(
            if (isWindows) t(
                "Tus datos siguen en este ordenador, cifrados, pero Windows no ha dado la llave. Pasa si se cambió la contraseña de Windows desde otra cuenta o si se copió la carpeta desde otro ordenador.",
                "Your data are still on this computer, encrypted, but Windows has not given the key. It happens if the password of Windows was changed from another account or if the folder was copied from another computer.",
            ) else t(
                "Tus datos siguen en este ordenador, cifrados, pero el llavero del sistema no ha dado la llave. Si estaba cerrado, ábrelo y vuelve a intentarlo.",
                "Your data are still on this computer, encrypted, but the keyring of the system has not given the key. If it was closed, open it and try again.",
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MainButton(t("Volver a intentarlo", "Try again"), onClick = onAgain)
        WaysOut(door, home, onKey, onAgain)
    }
}

@Composable
private fun WaysOut(door: DataKey, home: Home, onKey: suspend (ByteArray) -> Unit, onAgain: () -> Unit) {
    var isWriting by remember { mutableStateOf(false) }
    var isStarting by remember { mutableStateOf(false) }
    var isStuck by remember { mutableStateOf(false) }
    if (door.hasPaper) TextButton({ isWriting = true }) { Text(t("Usar la clave de recuperación", "Use the recovery key")) }
    TextButton({ isStarting = true }) { Text(t("Empezar de nuevo", "Start again")) }
    if (isWriting) RecoveryDialog({ isWriting = false }) { text ->
        val key = withContext(Dispatchers.IO) {
            DataKey.fromPaper(text)?.takeIf { EncryptedFiles.opens(home.data, it) }?.takeIf { attempt { door.keep(it, null) } != null }
        }
        key?.let { onKey(it) }
        key != null
    }
    if (isStarting) ConfirmDialog(
        t("¿Empezar de nuevo?", "Start again?"),
        t(
            "Urdimbre se abrirá vacía. Si sincronizas, conecta otra vez y todo volverá, salvo lo último que no llegara a subir. Si no sincronizas, solo tendrás lo que guardaras en una copia. Los datos de ahora no se borran: se apartan, cifrados, en la carpeta del programa.",
            "Urdimbre will open empty. If you synchronise, connect again and everything will come back, except the last things that did not get to be sent. If you do not, you will only have what you kept in a copy. The present data are not deleted: they are put aside, encrypted, in the folder of the program.",
        ),
        t("Empezar de nuevo", "Start again"), { isStarting = false },
    ) { if (attempt { door.startAgain() } != null) onAgain() else isStuck = true }
    if (isStuck) Notice(t("No se ha podido", "It could not be done"), t("Los datos siguen donde estaban.", "The data are where they were.")) { isStuck = false }
}
