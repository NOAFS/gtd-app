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
 * The key that opens the data, in a file encrypted with another one that the system keeps. It only changes
 * with [Renewal]. If the person sets a password, that file takes both: what the system keeps and the password.
 * So a short one is not enough for whoever takes the disk, nor the account for whoever sits at it. The
 * person can also choose that the password is enough, and then the system keeps nothing.
 */
class DataKey @JvmOverloads constructor(private val home: Home, private val keeper: (id: String) -> KeyKeeper = { systemKeeper(home, "data-system.key", "data $it") }) {
    private class Kept(val id: String, val salt: ByteArray?, val sealed: ByteArray, /** Whether the password is enough. */ val isAlone: Boolean, val hasPaper: Boolean)

    private fun about(id: String, salt: ByteArray?, isAlone: Boolean) =
        "urdimbre data key 1 $id ${if (salt == null) "open" else if (isAlone) "password alone" else "password"}"

    private val file = home.file(FILE)
    private val random = SecureRandom()

    private val exists get() = file.exists()

    /** Null if the file is damaged, which is the same as having lost the key. */
    private fun kept(): Kept? = if (!exists) null else runCatching {
        val all = Json.parseToJsonElement(file.readText()).jsonObject
        fun text(name: String) = all[name]?.jsonPrimitive?.contentOrNull
        val version = text("version")
        check(version == WITH_SYSTEM || version == ALONE) { "Of another version" }
        val salt = text("salt")?.let(Base64.getDecoder()::decode)
        check(version == WITH_SYSTEM || salt != null) { "Nothing protects it" }
        Kept(text("id")!!, salt, Base64.getDecoder().decode(text("key")!!), version == ALONE, text("paper") != "no")
    }.onFailure { println("The file of the key cannot be read: ${it.javaClass.simpleName}") }.getOrNull()

    val asksForPassword get() = kept()?.salt != null

    /** Whether the password is enough, without what the system keeps. */
    val isPasswordAlone get() = kept()?.isAlone == true

    /** Whether the person wants the key on paper. If it cannot be known, it may be what they need. */
    val hasPaper get() = kept()?.hasPaper != false

    /** Whether the key of the system is only in a file next to the data, because there is no keyring. */
    val isNextToTheData get() = kept()?.takeIf { !it.isAlone }?.let { (keeper(it.id) as? KeyringOrFile)?.isInFile } == true

    /** The key, or null if [password] is not the right one. Throws [KeyLost]. */
    fun open(password: String? = null): ByteArray? {
        val kept = kept() ?: throw KeyLost()
        if (kept.salt != null && password == null) return null
        val keeper = if (kept.isAlone) null else keeper(kept.id)
        val system = if (keeper == null) null else try {
            keeper.load() ?: throw KeyLost()
        } catch (e: KeyLost) {
            throw e
        } catch (e: Exception) {
            throw KeyLost(e)
        } catch (e: LinkageError) {
            throw KeyLost(e)
        }
        return try {
            unsealed(both(system, kept.salt, password), kept.sealed, about(kept.id, kept.salt, kept.isAlone)).also { (keeper as? KeyringOrFile)?.moveToKeyring() }
        } catch (e: GeneralSecurityException) {
            if (kept.salt != null) null else throw KeyLost(e)
        }
    }

    /** For data that may not be there yet. */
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
        for (name in DesktopSecrets.FILES + listOf(FILE, home.data.name)) {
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

    /**
     * From now on [key] is opened with [password], or without any if it is null. If the password is
     * [alone], the system keeps nothing. [hasPaper] only says whether to show the key: see [Renewal].
     */
    fun keep(key: ByteArray, password: String?, alone: Boolean = isPasswordAlone, hasPaper: Boolean = this.hasPaper) {
        val old = kept()
        if (alone && password != null) {
            val id = old?.id ?: UUID.randomUUID().toString()
            home.write(FILE, content(id, null, key, password, hasPaper))
            // Only once nothing needs it.
            if (old?.isAlone == false) attempt { keeper(id).delete() }
            return
        }
        val known = old?.let { attempt { keeper(it.id).load() } }
        val id = if (known != null) old.id else UUID.randomUUID().toString()
        // It is read again, because without it the data could not be opened.
        val system = known ?: ByteArray(KEY_BYTES).also(random::nextBytes).also {
            keeper(id).save(it)
            check(keeper(id).load().contentEquals(it)) { "The system has not kept the key" }
        }
        home.write(FILE, content(id, system, key, password, hasPaper))
    }

    /** What the file has to say for [key] to be opened as the present one is, and without any paper. */
    internal fun contentFor(key: ByteArray, password: String?): ByteArray {
        val kept = kept() ?: throw KeyLost()
        check((kept.salt != null) == (password != null)) { "It is opened in another way" }
        return content(kept.id, if (kept.isAlone) null else keeper(kept.id).load() ?: throw KeyLost(), key, password, hasPaper = false)
    }

    /** Without [system], only the password opens it. */
    private fun content(id: String, system: ByteArray?, key: ByteArray, password: String?, hasPaper: Boolean): ByteArray {
        val salt = password?.let { ByteArray(SALT_BYTES).also(random::nextBytes) }
        val sealed = sealed(both(system, salt, password), key, about(id, salt, isAlone = system == null))
        val text = Base64.getEncoder()::encodeToString
        return buildJsonObject {
            put("version", JsonPrimitive(if (system == null) ALONE else WITH_SYSTEM))
            put("id", JsonPrimitive(id))
            if (salt != null) put("salt", JsonPrimitive(text(salt)))
            put("key", JsonPrimitive(text(sealed)))
            if (!hasPaper) put("paper", JsonPrimitive("no"))
        }.toString().encodeToByteArray()
    }

    private fun both(system: ByteArray?, salt: ByteArray?, password: String?): ByteArray {
        val typed = if (salt == null) null else SCrypt.generate(bytesOf(password!!), salt, COST, 8, 1, KEY_BYTES)
        if (system == null) return derived(checkNotNull(typed) { "Nothing would protect it" }, "data alone".encodeToByteArray())
        return derived(system, "data".encodeToByteArray() + (typed ?: ByteArray(0)))
    }

    /** The same letter with an accent can be written in two ways, depending on the keyboard. */
    private fun bytesOf(password: String) = Normalizer.normalize(password, Normalizer.Form.NFC).encodeToByteArray()

    companion object {
        internal const val FILE = "data.key"

        // The versions of the file. One that does not know the second must not take it for damaged data.
        private const val WITH_SYSTEM = "1"
        private const val ALONE = "2"
        internal const val KEY_BYTES = 32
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
