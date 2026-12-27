// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.ui.StartLock
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The password without which the data of this computer cannot be read, and not only a door in front of them. */
class DesktopLock(private val door: DataKey, private val key: ByteArray) : StartLock {
    override var isOn by mutableStateOf(door.asksForPassword)
        private set

    private val isNextToTheData = door.isNextToTheData

    override suspend fun isRight(password: String) = withContext(Dispatchers.IO) { attempt { door.open(password) } != null }

    override suspend fun change(password: String?): Boolean {
        val isDone = withContext(Dispatchers.IO) { attempt { door.keep(key, password) } != null }
        isOn = door.asksForPassword
        return isDone
    }

    override val whatItDoes: String
        get() {
            val keeper = if (isWindows) "Windows" else t("el llavero del sistema", "the keyring of the system")
            val always = if (isNextToTheData) {
                t(
                    "Tus datos ya se guardan cifrados. Pero este ordenador no tiene un llavero donde guardar la llave, así que está en un archivo junto a ellos: quien copie la carpeta entera puede abrirlos, si no pones una contraseña.",
                    "Your data are already encrypted. But this computer has no keyring to keep the key, so it is in a file next to them: whoever copies the whole folder can open them, unless you set a password.",
                )
            } else {
                t(
                    "Tus datos ya se guardan cifrados, con una llave que guarda $keeper. Si alguien se lleva el disco sin saber cómo entrar en tu cuenta, no puede leerlos.",
                    "Your data are already encrypted, with a key that is kept by $keeper. If somebody takes the disk and cannot get into your account, they cannot read them.",
                )
            }
            val weak = if (isNextToTheData) t(" Aquí un PIN de pocos números se adivina probando: mejor varias palabras.", " Here a PIN of a few numbers can be guessed by trying: several words are better.") else ""
            return "$always\n\n" + t(
                "Con la contraseña, además, no puede abrirlos quien se siente aquí con tu cuenta abierta, ni otro programa. Se pide cada vez que abres Urdimbre, y no protege mientras está abierto.",
                "With the password, neither can whoever sits here with your account open, nor another program. It is asked for each time you open Urdimbre, and does not protect while it is open.",
            ) + weak
        }

    override val ifForgotten: String
        get() = t(
            "Nadie puede recuperarla. Entrarás con la clave de recuperación, si la guardaste. Sin ella puedes empezar de nuevo: si sincronizas, todo vuelve al conectar otra vez.",
            "Nobody can recover it. You can get in with the recovery key, if you kept it. Without it you can start again: if you synchronise, everything comes back on connecting again.",
        )

    override val recoveryKey get() = DataKey.toPaper(key)
}
