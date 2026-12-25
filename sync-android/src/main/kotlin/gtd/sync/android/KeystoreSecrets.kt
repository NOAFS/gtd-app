// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import gtd.sync.SecretStore
import gtd.sync.UnreadableSecrets
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the secrets in a file encrypted with a key that never leaves the phone's secure hardware.
 * A copy of the file is useless on another phone, and it is left out of backups.
 *
 * If the system loses the key, as can happen when it is updated, the secrets are lost and the
 * folder has to be connected again with its password. What is on the phone does not depend on it.
 * It can also fail for a moment, so nothing is deleted when reading: the next time may go well.
 */
class KeystoreSecrets(context: Context, private val name: String = "sync") : SecretStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "$name.secret"))
    private var cache: String? = null

    @Synchronized
    override fun load(): String? {
        cache?.let { return it }
        if (!file.baseFile.exists()) return null
        return try {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance(ALGORITHM)
            // Without a new key in its place, which would make a passing failure final.
            val key = keyStore().getKey(name, null) ?: throw UnrecoverableKeyException("There is no key")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString().also { cache = it }
        } catch (e: Exception) {
            if (!isExpected(e)) throw e
            Log.w("gtd-sync", "The secrets cannot be read: ${e.javaClass.simpleName}")
            throw UnreadableSecrets(e)
        }
    }

    @Synchronized
    override fun save(secret: String?) {
        if (secret == null) {
            file.delete()
            keyStore().deleteEntry(name)
            cache = null
            return
        }
        // Synchronising saves its state at each step, and nearly always nothing has changed.
        if (secret == cache && file.baseFile.exists()) return
        val sealed = sealed(secret.encodeToByteArray())
        val out = file.startWrite()
        try {
            out.write(sealed)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
        cache = secret
    }

    /**
     * The system can refuse for a moment, above all the first time, when it makes the key. If it
     * goes on refusing, the key is no longer valid and another one takes its place.
     */
    private fun sealed(plain: ByteArray): ByteArray {
        for (attempt in 1..ATTEMPTS) {
            try {
                val cipher = encryptor()
                return cipher.iv + cipher.doFinal(plain)
            } catch (e: Exception) {
                if (!isExpected(e) || attempt == ATTEMPTS) throw e
                Log.w("gtd-sync", "The secrets cannot be saved: ${e.javaClass.simpleName}")
                Thread.sleep(PAUSE * attempt)
                if (attempt == ATTEMPTS - 1) runCatching { keyStore().deleteEntry(name) }
            }
        }
        error("It has either returned or thrown")
    }

    private fun encryptor() = Cipher.getInstance(ALGORITHM).apply { init(Cipher.ENCRYPT_MODE, key()) }

    private fun key(): SecretKey = keyStore().getKey(name, null) as SecretKey? ?: newKey()

    private fun newKey(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(name, purposes)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    /** The ways in which Android says that a key, or what was encrypted with it, is not good. */
    private fun isExpected(e: Exception) =
        e is GeneralSecurityException || e is ProviderException || e is IOException || e is IllegalArgumentException

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val ATTEMPTS = 4
        const val PAUSE = 150L
    }
}
