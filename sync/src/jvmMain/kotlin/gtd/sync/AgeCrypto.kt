// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kage.Age
import kage.Identity
import kage.Recipient
import kage.crypto.mlkem.MlKem768X25519Identity
import kage.crypto.mlkem.MlKem768X25519Recipient
import kage.crypto.scrypt.ScryptIdentity
import kage.crypto.scrypt.ScryptRecipient
import kage.crypto.x25519.X25519Identity
import kage.errors.ScryptIdentityException

/**
 * Files in the age format (https://age-encryption.org/v1), through the kage library, so that
 * they can also be opened with the age command and without this app:
 *
 *     age -d -o key.txt key.age
 *     age -d -i key.txt some-file.age | gunzip
 *
 * With age, whoever knows the public half of a key can create files for it. That half is not
 * written anywhere in the folder, so the server can neither read files nor make new ones.
 *
 * New keys are hybrid: ML-KEM-768, for whoever may have a quantum computer one day, together with
 * X25519. Those of the first folders are only X25519, and can still be read. With a password there is
 * no public half and nothing that a quantum computer opens faster in practice.
 */
class AgeCrypto(
    /**
     * Cost of testing a password: 64 MB of memory. The usual 18 needs 256 MB, more than what
     * Android gives an app on many phones, and would make restoring impossible there.
     */
    private val workFactor: Int = 16,
) : Crypto {
    private val random = SecureRandom()

    override fun newKey(): String = MlKem768X25519Identity.new().encodeToString()

    private fun isPostQuantum(key: String) = key.startsWith(HYBRID_KEY)

    override fun lockKey(key: String, password: String): ByteArray =
        encrypt(ScryptRecipient(bytesOf(password), workFactor), "$key\n".toByteArray())

    override fun unlockKey(locked: ByteArray, password: String): String? {
        val key = decryptWithPassword(password, locked)?.decodeToString()?.trim() ?: return null
        identity(key)
        return key
    }

    override fun seal(key: String, lines: Sequence<String>): ByteArray =
        encrypt(recipient(key), compress(lines))

    override fun open(key: String, sealed: ByteArray): Sequence<String> = decompress(decrypt(identity(key), sealed))

    override fun sealWithPassword(password: String, lines: Sequence<String>): ByteArray =
        encrypt(ScryptRecipient(bytesOf(password), workFactor), compress(lines))

    override fun openWithPassword(password: String, sealed: ByteArray): Sequence<String>? =
        decryptWithPassword(password, sealed)?.let(::decompress)

    /** [key] has to be one of [newKey], and not of those of the first folders. */
    override fun publicHalf(key: String): String = decoded { MlKem768X25519Identity.decode(key).recipient().encodeToString() }

    /** Encrypts [plain] as it is, for whoever has the key of [publicHalf]. */
    fun sealFor(publicHalf: String, plain: ByteArray): ByteArray = encrypt(decoded { MlKem768X25519Recipient.decode(publicHalf) }, plain)

    override fun sealFor(publicHalf: String, lines: Sequence<String>): ByteArray = sealFor(publicHalf, compress(lines))

    override fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    override fun randomSuffix(): String =
        String(CharArray(6) { SUFFIX_CHARACTERS[random.nextInt(SUFFIX_CHARACTERS.length)] })

    private fun identity(key: String): Identity = decoded { if (isPostQuantum(key)) MlKem768X25519Identity.decode(key) else X25519Identity.decode(key) }

    private fun recipient(key: String): Recipient =
        decoded { if (isPostQuantum(key)) MlKem768X25519Identity.decode(key).recipient() else X25519Identity.decode(key).recipient() }

    private fun <T> decoded(decode: () -> T): T = try {
        decode()
    } catch (_: Exception) {
        // The cause is left out because its message may contain the key.
        throw DamagedFileException("It is not a key")
    }

    private fun encrypt(recipient: Recipient, plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(plain.size + 1024)
        Age.encryptStream(listOf(recipient), ByteArrayInputStream(plain), out)
        return out.toByteArray()
    }

    /** Everything is checked before returning anything. */
    private fun decrypt(identity: Identity, sealed: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(sealed.size)
        try {
            Age.decryptStream(listOf(identity), ByteArrayInputStream(sealed), out)
        } catch (e: Exception) {
            // Besides its own exceptions, kage lets others through when the header is garbage.
            throw DamagedFileException("It cannot be decrypted", e)
        }
        return out.toByteArray()
    }

    private fun decryptWithPassword(password: String, sealed: ByteArray): ByteArray? = try {
        decrypt(ScryptIdentity(bytesOf(password)), sealed)
    } catch (e: DamagedFileException) {
        // With a cause, it was the encryption that did not match, and not the shape of the file.
        val reason = e.cause
        if (reason is ScryptIdentityException && reason.cause != null) null else throw e
    } catch (e: OutOfMemoryError) {
        throw DamagedFileException("It asks for more memory than the phone can give", e)
    }

    private fun compress(lines: Sequence<String>): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).bufferedWriter().use { writer ->
            for (line in lines) {
                writer.write(line)
                writer.write("\n")
            }
        }
        return out.toByteArray()
    }

    private fun decompress(bytes: ByteArray): Sequence<String> = sequence {
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader().use { yieldAll(it.lineSequence()) }
        } catch (e: IOException) {
            throw DamagedFileException("It cannot be decompressed", e)
        }
    }

    /** The same password typed on two keyboards can arrive written in two ways, as with accents. */
    private fun bytesOf(password: String) =
        Normalizer.normalize(password.trim(), Normalizer.Form.NFC).toByteArray()

    private companion object {
        /** How the age format begins a hybrid secret key. */
        const val HYBRID_KEY = "AGE-SECRET-KEY-PQ-1"
        const val SUFFIX_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789"
    }
}
