// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.ptr.PointerByReference
import gtd.sync.SecretStore
import gtd.sync.UnreadableSecrets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where the key that opens the secrets is. Anything can fail, and says so by throwing. */
interface KeyKeeper {
    /** Null if there is none. */
    fun load(): ByteArray?
    fun save(key: ByteArray)
    fun delete()
}

/**
 * The password of the server and the key of the folder, in a file encrypted with a key that the
 * system keeps: Windows ties it to the user's account, and Linux puts it in the user's keyring.
 */
class DesktopSecrets(private val home: Home, private val keeper: KeyKeeper = systemKeeper(home)) : SecretStore {
    private var key: ByteArray? = null

    /** The connection that is halfway, in a file of its own with the same key. */
    val connecting = object : SecretStore {
        override fun load() = read(CONNECTING)
        override fun save(secret: String?) = write(CONNECTING, secret)
    }

    override fun load() = read(FILE)
    override fun save(secret: String?) = write(FILE, secret)

    @Synchronized
    private fun read(name: String): String? {
        val file = home.file(name)
        if (!file.exists()) return null
        return try {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(knownKey() ?: error("The key is gone"), "AES"), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (e: Exception) {
            println("The secrets cannot be read: $e")
            throw UnreadableSecrets(e)
        } catch (e: LinkageError) {
            throw UnreadableSecrets(e)
        }
    }

    @Synchronized
    private fun write(name: String, secret: String?) {
        if (secret == null) {
            // The key goes with the last thing that it opens.
            if (!home.file(name).delete() || listOf(FILE, CONNECTING).any { home.file(it).exists() }) return
            key = null
            attempt { keeper.delete() }
            return
        }
        // If there is something but it cannot be opened, another key takes its place.
        val good = attempt(::knownKey) ?: newKey()
        val cipher = Cipher.getInstance(ALGORITHM).apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(good, "AES")) }
        home.write(name, cipher.iv + cipher.doFinal(secret.encodeToByteArray()))
    }

    private fun knownKey(): ByteArray? = key ?: keeper.load()?.also { key = it }

    private fun newKey() = ByteArray(32).also(SecureRandom()::nextBytes).also {
        keeper.save(it)
        key = it
    }

    private companion object {
        const val FILE = "sync.secret"
        const val CONNECTING = "connecting.secret"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** What [work] gives, or null if this system cannot do it. */
private fun <T> attempt(work: () -> T): T? = try {
    work()
} catch (e: Exception) {
    println("Not possible here: $e")
    null
} catch (e: LinkageError) {
    // A library that is not installed.
    println("Not possible here: $e")
    null
}

fun systemKeeper(home: Home): KeyKeeper = if (isWindows) WindowsKey(home) else KeyringOrFile(Keyring(home.folder.absolutePath), FileKey(home))

/** Only the same user of the same Windows can open it. */
class WindowsKey(private val home: Home) : KeyKeeper {
    private val file = home.file("sync.key")
    override fun load() = if (file.exists()) Crypt32Util.cryptUnprotectData(file.readBytes()) else null
    override fun save(key: ByteArray) = home.write(file.name, Crypt32Util.cryptProtectData(key))
    override fun delete() {
        file.delete()
    }
}

/** Without a keyring, the key is only as safe as the user's own files. */
class FileKey(private val home: Home) : KeyKeeper {
    private val file = home.file("sync.key")
    val exists get() = file.exists()
    override fun load() = if (file.exists()) file.readBytes() else null
    override fun save(key: ByteArray) = home.write(file.name, key)
    override fun delete() {
        file.delete()
    }
}

class KeyringOrFile(private val keyring: KeyKeeper, private val file: FileKey) : KeyKeeper {
    override fun load(): ByteArray? = file.load() ?: keyring.load()

    override fun save(key: ByteArray) {
        // Some desktops say yes and keep nothing, so it is read again.
        val isKept = attempt {
            keyring.save(key)
            keyring.load()
        }.contentEquals(key)
        if (isKept) file.delete() else file.save(key)
    }

    override fun delete() {
        val wasInFile = file.exists
        file.delete()
        if (!wasInFile) keyring.delete()
    }
}

/** The keyring of GNOME, KDE and others, through libsecret. [name] tells apart several folders. */
class Keyring(private val name: String) : KeyKeeper {
    private fun <T> call(work: (PointerByReference) -> T): T {
        val error = PointerByReference()
        val result = work(error)
        // GError: domain, code, message.
        error.value?.let { throw GeneralSecurityException("Keyring: ${it.getPointer(8).getString(0)}") }
        return result
    }

    override fun load(): ByteArray? {
        val found = call { LibSecret.library.secret_password_lookup_sync(LibSecret.schema, null, it, "folder", name, null) } ?: return null
        return try {
            Base64.getDecoder().decode(found.getString(0))
        } finally {
            LibSecret.library.secret_password_free(found)
        }
    }

    override fun save(key: ByteArray) {
        val text = Base64.getEncoder().encodeToString(key)
        check(call { LibSecret.library.secret_password_store_sync(LibSecret.schema, null, "Urdimbre", text, null, it, "folder", name, null) }) { "The keyring refused" }
    }

    override fun delete() {
        call { LibSecret.library.secret_password_clear_sync(LibSecret.schema, null, it, "folder", name, null) }
    }
}

@Suppress("FunctionName")
private interface LibSecret : Library {
    fun secret_password_lookup_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Pointer?
    fun secret_password_store_sync(schema: Pointer, collection: String?, label: String, password: String, cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Boolean
    fun secret_password_clear_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Boolean
    fun secret_password_free(password: Pointer)

    /** It lasts as long as the program: GLib crashes if it is unloaded and loaded again. */
    companion object {
        private const val RTLD_LAZY = 0x1
        private const val RTLD_NODELETE = 0x1000

        val library: LibSecret by lazy {
            Native.load(
                "libsecret-1.so.0", LibSecret::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8", Library.OPTION_OPEN_FLAGS to (RTLD_LAZY or RTLD_NODELETE)),
            )
        }

        private fun text(value: String) = Memory(value.length + 1L).apply { setString(0, value) }
        private val schemaName = text("io.github.noafs.urdimbre")
        private val attributeName = text("folder")

        /** SecretSchema: name, flags, and up to 32 attributes that end with an empty one. */
        val schema = Memory(1024).apply {
            clear()
            setPointer(0, schemaName)
            setPointer(2L * Native.POINTER_SIZE, attributeName)
        }
    }
}
