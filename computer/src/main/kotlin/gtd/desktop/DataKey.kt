// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.generators.SCrypt

/** The key of the data cannot be had. They are still there: it may only be that the keyring is closed. */
class KeyLost(cause: Throwable? = null) : Exception("The key of the data cannot be read", cause)

/**
 * The key that opens the data, which never changes, in a file encrypted with another one that the system
 * keeps. If the person sets a password, that file takes both: what the system keeps and the password.
 * So a short one is not enough for whoever takes the disk, nor the account for whoever sits at it.
 */
class DataKey @JvmOverloads constructor(private val home: Home, private val keeper: (id: String) -> KeyKeeper = { systemKeeper(home, "data-system.key", "data $it") }) {
    private class Kept(val id: String, val salt: ByteArray?, val sealed: ByteArray)

    private fun about(id: String, salt: ByteArray?) = "urdimbre data key 1 $id ${if (salt == null) "open" else "password"}"

    private val file = home.file(FILE)
    private val random = SecureRandom()

    private val exists get() = file.exists()

    /** Null if the file is damaged, which is the same as having lost the key. */
    private fun kept(): Kept? = if (!exists) null else runCatching {
        val all = Json.parseToJsonElement(file.readText()).jsonObject
        fun text(name: String) = all[name]?.jsonPrimitive?.contentOrNull
        check(text("version") == "1") { "Of another version" }
        Kept(text("id")!!, text("salt")?.let(Base64.getDecoder()::decode), Base64.getDecoder().decode(text("key")!!))
    }.onFailure { println("The file of the key cannot be read: ${it.javaClass.simpleName}") }.getOrNull()

    val asksForPassword get() = kept()?.salt != null

    /** Whether the key of the system is only in a file next to the data, because there is no keyring. */
    val isNextToTheData get() = kept()?.let { (keeper(it.id) as? KeyringOrFile)?.isInFile } == true

    /** The key, or null if [password] is not the right one. Throws [KeyLost]. */
    fun open(password: String? = null): ByteArray? {
        val kept = kept() ?: throw KeyLost()
        if (kept.salt != null && password == null) return null
        val system = try {
            keeper(kept.id).load() ?: throw KeyLost()
        } catch (e: KeyLost) {
            throw e
        } catch (e: Exception) {
            throw KeyLost(e)
        } catch (e: LinkageError) {
            throw KeyLost(e)
        }
        return try {
            unsealed(both(system, kept.salt, password), kept.sealed, about(kept.id, kept.salt))
        } catch (e: GeneralSecurityException) {
            if (kept.salt != null) null else throw KeyLost(e)
        }
    }

    /** For data that are not there yet, or that an earlier version left without encryption. */
    fun openOrCreate(): ByteArray? = when {
        exists -> open()
        File(home.data, EncryptedFiles.NAME).exists() -> throw KeyLost()
        else -> create()
    }

    /**
     * For whoever cannot open the data in any way: leaves them aside, with their key as it was, and starts
     * without any. Gives the folder where they are now.
     */
    fun startAgain(): File {
        val aside = home.file("aside-${System.currentTimeMillis()}")
        check(aside.mkdirs())
        // The data last: until they are gone, a missing key does not mean that everything is new.
        for (name in listOf("sync.secret", "connecting.secret", FILE, home.data.name)) {
            val file = home.file(name)
            if (file.exists()) Files.move(file.toPath(), File(aside, name).toPath(), ATOMIC_MOVE)
        }
        return aside
    }

    /** For when nothing is kept any more. */
    fun forget() {
        kept()?.let { attempt { keeper(it.id).delete() } }
        file.delete()
    }

    /** A new key for new data. */
    private fun create(): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes).also { keep(it, null) }

    /** From now on [key] is opened with [password], or without any if it is null. */
    fun keep(key: ByteArray, password: String?) {
        val old = kept()
        val known = old?.let { attempt { keeper(it.id).load() } }
        val id = if (known != null) old.id else UUID.randomUUID().toString()
        // It is read again, because without it the data could not be opened.
        val system = known ?: ByteArray(KEY_BYTES).also(random::nextBytes).also {
            keeper(id).save(it)
            check(keeper(id).load().contentEquals(it)) { "The system has not kept the key" }
        }
        val salt = password?.let { ByteArray(SALT_BYTES).also(random::nextBytes) }
        val sealed = sealed(both(system, salt, password), key, about(id, salt))
        val text = Base64.getEncoder()::encodeToString
        val all = buildJsonObject {
            put("version", JsonPrimitive("1"))
            put("id", JsonPrimitive(id))
            if (salt != null) put("salt", JsonPrimitive(text(salt)))
            put("key", JsonPrimitive(text(sealed)))
        }
        home.write(FILE, all.toString().encodeToByteArray())
    }

    private fun both(system: ByteArray, salt: ByteArray?, password: String?): ByteArray {
        val typed = if (salt == null) ByteArray(0) else SCrypt.generate(bytesOf(password!!), salt, COST, 8, 1, KEY_BYTES)
        return derived(system, "data".encodeToByteArray() + typed)
    }

    /** The same letter with an accent can be written in two ways, depending on the keyboard. */
    private fun bytesOf(password: String) = Normalizer.normalize(password, Normalizer.Form.NFC).encodeToByteArray()

    companion object {
        private const val FILE = "data.key"
        private const val KEY_BYTES = 32
        private const val SALT_BYTES = 16

        // Each attempt takes 64 MB of memory, as with the password of the folder.
        private const val COST = 1 shl 16

        // Without the letters that are taken for a number.
        private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val CHECK_BYTES = 3

        /** A key for another [use], from which [key] cannot be found out. */
        fun derived(key: ByteArray, use: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(use)

        private fun check(key: ByteArray) = derived(key, "recovery".encodeToByteArray()).copyOf(CHECK_BYTES)

        /** [key] in 56 letters and numbers that can be written on paper, with three bytes to notice a slip. */
        fun toPaper(key: ByteArray): String {
            val bits = (key + check(key)).joinToString("") { (it.toInt() and 0xFF).toString(2).padStart(8, '0') }
            return bits.chunked(5) { LETTERS[it.toString().toInt(2)] }.joinToString("").chunked(4).joinToString("-")
        }

        /** The key that [toPaper] wrote, or null if it is not one or there is some slip. */
        fun fromPaper(text: String): ByteArray? {
            val clean = text.uppercase().filter(Char::isLetterOrDigit).replace('O', '0').replace('I', '1').replace('L', '1')
            if (clean.length != (KEY_BYTES + CHECK_BYTES) * 8 / 5 || clean.any { it !in LETTERS }) return null
            val bytes = clean.map { LETTERS.indexOf(it).toString(2).padStart(5, '0') }.joinToString("").chunked(8) { it.toString().toInt(2).toByte() }.toByteArray()
            val key = bytes.copyOf(KEY_BYTES)
            return key.takeIf { check(it).contentEquals(bytes.copyOfRange(KEY_BYTES, bytes.size)) }
        }
    }
}

/** Gives other secrets a key that comes from the one of the data, and that nobody has to keep. */
class DerivedKey(private val key: ByteArray) : KeyKeeper {
    override fun load() = DataKey.derived(key, "sync".encodeToByteArray())
    override fun save(key: ByteArray) = error("It always comes from the same one")
    override fun delete() = Unit
}
