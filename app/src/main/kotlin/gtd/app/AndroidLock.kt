// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.R
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import gtd.ui.LockScreen
import gtd.ui.PhoneLock
import gtd.ui.StartLock
import gtd.ui.t
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A door in front of the app, for whoever has the phone unlocked in the hand. The data do not depend on it:
 * Android already encrypts them, and the widget, the reminders and the synchronisation need them with the
 * app closed. So forgetting the password loses nothing by itself.
 */
class AndroidLock(private val context: Context, private val now: () -> Long = SystemClock::elapsedRealtime) : StartLock {
    private class Kept(val salt: ByteArray, val hash: ByteArray, val isNumber: Boolean, val allowsPhone: Boolean, val mistakes: Int)

    private val file = AtomicFile(File(context.noBackupFilesDir, "start.lock"))
    private var kept by mutableStateOf(read())

    override val isOn get() = kept != null
    override val isNumber get() = kept?.isNumber == true

    /** Whether the app is hidden until the person says who they are. */
    var isClosed by mutableStateOf(isOn)
        private set

    /** Seconds until another password can be tried. After closing the app by force they begin again. */
    var wait by mutableIntStateOf(if ((kept?.mistakes ?: 0) >= FREE_MISTAKES) SECONDS else 0)
        private set

    private var leftAt: Long? = null
    private var isWaitingForAnswer = false

    private fun read(): Kept? {
        if (!file.baseFile.exists()) return null
        return try {
            val all = JSONObject(file.readFully().decodeToString())
            fun bytes(name: String) = Base64.getDecoder().decode(all.getString(name))
            Kept(bytes("salt"), bytes("hash"), all.getBoolean("isNumber"), all.getBoolean("allowsPhone"), all.getInt("mistakes"))
        } catch (e: Exception) {
            // It is written whole or not at all, so this is not expected. Nothing would open with it.
            Log.e("gtd", "The lock cannot be read: ${e.javaClass.simpleName}")
            Kept(ByteArray(1), ByteArray(0), isNumber = false, allowsPhone = true, mistakes = 0)
        }
    }

    private fun write(new: Kept?): Boolean {
        if (new == null) {
            file.delete()
        } else {
            val text = Base64.getEncoder()::encodeToString
            val all = JSONObject().put("salt", text(new.salt)).put("hash", text(new.hash)).put("isNumber", new.isNumber)
                .put("allowsPhone", new.allowsPhone).put("mistakes", new.mistakes)
            val out = file.startWrite()
            try {
                out.write(all.toString().encodeToByteArray())
                file.finishWrite(out)
            } catch (e: java.io.IOException) {
                file.failWrite(out)
                Log.w("gtd", "The lock cannot be saved: ${e.javaClass.simpleName}")
                return false
            }
        }
        kept = new
        return true
    }

    private fun hash(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)).encoded

    override suspend fun isRight(password: String): Boolean = withContext(Dispatchers.Default) {
        val now = kept ?: return@withContext true
        if (wait > 0) return@withContext false
        val isRight = MessageDigest.isEqual(hash(password, now.salt), now.hash)
        val mistakes = if (isRight) 0 else now.mistakes + 1
        if (mistakes != now.mistakes) write(Kept(now.salt, now.hash, now.isNumber, now.allowsPhone, mistakes))
        if (mistakes >= FREE_MISTAKES) wait = SECONDS
        isRight
    }

    override suspend fun change(password: String?): Boolean = withContext(Dispatchers.Default) {
        if (password == null) return@withContext write(null)
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        write(Kept(salt, hash(password, salt), password.all { it in '0'..'9' }, kept?.allowsPhone ?: true, 0))
    }

    suspend fun countDown() {
        while (wait > 0) {
            delay(1_000)
            wait--
        }
    }

    fun open() {
        isClosed = false
    }

    /** The app goes away from the screen. */
    fun leave() {
        leftAt = now()
    }

    /** Going out to choose a file or to accept something in the browser must not end in the lock. */
    fun waitForAnswer() {
        isWaitingForAnswer = true
    }

    fun comeBack() {
        val away = now() - (leftAt ?: return)
        if (isOn && away > if (isWaitingForAnswer) LONG_ABSENCE else SHORT_ABSENCE) isClosed = true
        leftAt = null
        isWaitingForAnswer = false
    }

    override val whatItDoes
        get() = t(
            "De quien coja tu teléfono desbloqueado: no podrá abrir Urdimbre. Se pide al abrirla y al volver después de un minuto. La app tampoco se verá en las apps recientes.\n\n" +
                "El widget y los avisos siguen mostrando tus tareas. Android ya cifra lo que hay en el teléfono, así que esto no cambia cómo se guardan los datos.",
            "From whoever takes your phone unlocked: they cannot open Urdimbre. It is asked for on opening it and on coming back after a minute. The app is not seen in the recent apps either.\n\n" +
                "The widget and the reminders go on showing your tasks. Android already encrypts what is on the phone, so this does not change how the data are kept.",
        )

    override val ifForgotten
        get() = t(
            "Entra con la huella o el bloqueo del teléfono, si lo dejaste permitido. Si no, solo queda borrar los datos de la app en los ajustes de Android y conectar otra vez con tu servidor o recuperar una copia.",
            "Get in with the fingerprint or the lock of the phone, if you left it allowed. Otherwise, the only way is to delete the data of the app in the settings of Android and connect again with your server or restore a copy.",
        )

    /** Null on a phone that opens without asking for anything. */
    override val phone: PhoneLock? get() = asksPhone.takeIf { context.getSystemService(KeyguardManager::class.java).isDeviceSecure }

    private val asksPhone = object : PhoneLock {
        override val isAllowed get() = kept?.allowsPhone == true

        override fun allow(on: Boolean) {
            kept?.let { write(Kept(it.salt, it.hash, it.isNumber, on, it.mistakes)) }
        }

        override suspend fun ask(): Boolean = suspendCancellableCoroutine { waiting ->
            val cancel = CancellationSignal()
            waiting.invokeOnCancellation { cancel.cancel() }
            val question = BiometricPrompt.Builder(context).setTitle(t("Abrir Urdimbre", "Open Urdimbre"))
            if (SDK_INT >= R) question.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") question.setDeviceCredentialAllowed(true)
            fun answer(isRight: Boolean) {
                if (waiting.isActive) waiting.resume(isRight)
            }
            // On some phones the lock is another screen, and the app goes away while it is there.
            waitForAnswer()
            question.build().authenticate(cancel, context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = answer(true)
                override fun onAuthenticationError(code: Int, message: CharSequence?) = answer(false)
            })
        }
    }

    private companion object {
        const val ROUNDS = 120_000
        const val FREE_MISTAKES = 5
        const val SECONDS = 30
        const val SHORT_ABSENCE = 60_000L
        const val LONG_ABSENCE = 10 * 60_000L
    }
}

/** [content], or the question that has to be answered before. What was open is found again as it was. */
@Composable
fun Guarded(lock: AndroidLock, content: @Composable () -> Unit) {
    val saved = rememberSaveableStateHolder()
    if (!lock.isClosed) return saved.SaveableStateProvider("app", content)
    LaunchedEffect(lock.wait > 0) { lock.countDown() }
    val phone = lock.phone?.takeIf { it.isAllowed }
    LockScreen(lock.isNumber, lock.ifForgotten, lock.wait, onPhone = phone?.let { { if (it.ask()) lock.open() } }) { password ->
        lock.isRight(password).also { if (it) lock.open() }
    }
}
