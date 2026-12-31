// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.sync.Passwords
import gtd.ui.LockChoices
import gtd.ui.StartLock
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The password without which the data of this computer cannot be read, and not only a door in front of them. */
class DesktopLock(
    private val door: DataKey,
    private val key: ByteArray,
    /** Changes the key, for which the program closes the data and opens them again. */
    private val renew: (password: String?) -> Unit,
) : StartLock, LockChoices {
    override var isOn by mutableStateOf(door.asksForPassword)
        private set
    override var isPasswordAlone by mutableStateOf(door.isPasswordAlone)
        private set
    override var hasRecovery by mutableStateOf(door.hasPaper)
        private set
    private var isNextToTheData by mutableStateOf(door.isNextToTheData)

    override val choices get() = this

    // With the key of the system beside the data, asking for it as well protects from nobody.
    override val canBeAlone get() = isPasswordAlone || !isNextToTheData
    override val system get() = if (isWindows) "Windows" else t("el llavero del sistema", "the keyring of the system")
    override fun isEnoughAlone(password: String) = Passwords.isAcceptable(password)

    override suspend fun isRight(password: String) = withContext(Dispatchers.IO) { attempt { door.open(password) } != null }

    override suspend fun change(password: String?): Boolean {
        val isDone = withContext(Dispatchers.IO) { attempt { door.keep(key, password) } != null }
        look()
        return isDone
    }

    override suspend fun leaveAlone(yes: Boolean, password: String): Boolean {
        val isDone = withContext(Dispatchers.IO) { attempt { door.keep(key, password, alone = yes) } != null }
        look()
        return isDone
    }

    override suspend fun allowRecovery(yes: Boolean, password: String?): Boolean {
        if (!yes) {
            renew(password)
            return true
        }
        val isDone = withContext(Dispatchers.IO) { attempt { door.keep(key, password, hasPaper = true) } != null }
        look()
        return isDone
    }

    private fun look() {
        isOn = door.asksForPassword
        isPasswordAlone = door.isPasswordAlone
        hasRecovery = door.hasPaper
        isNextToTheData = door.isNextToTheData
    }

    override val whatItDoes: String
        get() {
            if (isPasswordAlone) return t(
                "Tus datos se guardan cifrados con tu contraseña y nada más. Quien copie el disco o la carpeta puede probar contraseñas sin límite, así que solo los protege que la tuya sea larga. Tampoco puede abrirlos quien se siente aquí con tu cuenta abierta, ni otro programa. Se pide cada vez que abres Urdimbre, y no protege mientras está abierto.",
                "Your data are encrypted with your password and nothing else. Whoever copies the disk or the folder can try passwords without limit, so they are only protected if yours is long. Neither can whoever sits here with your account open open them, nor another program. It is asked for each time you open Urdimbre, and does not protect while it is open.",
            )
            val always = if (isNextToTheData) {
                t(
                    "Tus datos ya se guardan cifrados. Pero este ordenador no tiene un llavero donde guardar la llave, así que está en un archivo junto a ellos: quien copie la carpeta entera puede abrirlos, si no pones una contraseña.",
                    "Your data are already encrypted. But this computer has no keyring to keep the key, so it is in a file next to them: whoever copies the whole folder can open them, unless you set a password.",
                )
            } else {
                t(
                    "Tus datos ya se guardan cifrados, con una llave que guarda $system. Si alguien se lleva el disco sin saber cómo entrar en tu cuenta, no puede leerlos.",
                    "Your data are already encrypted, with a key that is kept by $system. If somebody takes the disk and cannot get into your account, they cannot read them.",
                )
            }
            val weak = if (isNextToTheData) t(" Aquí un PIN de pocos números se adivina probando: mejor varias palabras.", " Here a PIN of a few numbers can be guessed by trying: several words are better.") else ""
            return "$always\n\n" + t(
                "Con la contraseña, además, no puede abrirlos quien se siente aquí con tu cuenta abierta, ni otro programa. Se pide cada vez que abres Urdimbre, y no protege mientras está abierto.",
                "With the password, neither can whoever sits here with your account open, nor another program. It is asked for each time you open Urdimbre, and does not protect while it is open.",
            ) + weak
        }

    override val ifForgotten: String
        get() = if (!hasRecovery) t(
            "Nadie puede recuperarla, y has quitado la clave de recuperación. Solo podrás empezar de nuevo: si sincronizas, todo vuelve al conectar otra vez. Si no, solo tendrás lo que guardaras en una copia.",
            "Nobody can recover it, and you have taken away the recovery key. You will only be able to start again: if you synchronise, everything comes back on connecting again. If not, you will only have what you kept in a copy.",
        ) else t(
            "Nadie puede recuperarla. Entrarás con la clave de recuperación, si la guardaste. Sin ella puedes empezar de nuevo: si sincronizas, todo vuelve al conectar otra vez.",
            "Nobody can recover it. You can get in with the recovery key, if you kept it. Without it you can start again: if you synchronise, everything comes back on connecting again.",
        )

    override val recoveryKey get() = if (hasRecovery) DataKey.toPaper(key) else null
}
