// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.ptr.PointerByReference
import gtd.sync.SecretStore
import gtd.sync.UnreadableSecrets
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where the key that opens the secrets is. Anything can fail, and says so by throwing. */
interface KeyKeeper {
    /** Whether it can keep something now without asking the person anything. */
    val isOpen: Boolean get() = true

    /** Null if there is none. */
    fun load(): ByteArray?
    fun save(key: ByteArray)
    fun delete()
}

/**
 * The password of the server and the key of the folder, in a file encrypted with a key that comes from
 * the one of the data: whoever could open them would get the data from the server.
 */
class DesktopSecrets(private val home: Home, private val keeper: KeyKeeper) : SecretStore {
    private var key: ByteArray? = null
    private var isClosed = false

    /** From now on it writes nothing: whatever is still halfway must not put back secrets with an old key. */
    @Synchronized
    fun close() {
        isClosed = true
    }

    /** The connection that is halfway, in a file of its own with the same key. */
    val connecting = object : SecretStore {
        override fun load() = read(CONNECTING)
        override fun save(secret: String?) = write(CONNECTING, secret)
    }

    override fun load() = read(FILE)
    override fun save(secret: String?) = write(FILE, secret)

    @Synchronized
    private fun read(name: String): String? {
        if (!home.file(name).exists()) return null
        return try {
            opened(name)
        } catch (e: Exception) {
            println("The secrets cannot be read: $e")
            throw UnreadableSecrets(e)
        } catch (e: LinkageError) {
            throw UnreadableSecrets(e)
        }
    }

    private fun opened(name: String): String =
        unsealed(knownKey() ?: error("The key is gone"), home.file(name).readBytes()).decodeToString()

    @Synchronized
    private fun write(name: String, secret: String?) {
        check(!isClosed) { "The program has closed" }
        if (secret == null) {
            // The key goes with the last thing that it opens.
            if (!home.file(name).delete() || listOf(FILE, CONNECTING).any { home.file(it).exists() }) return
            key = null
            attempt { keeper.delete() }
            return
        }
        // If there is something but it cannot be opened, another key takes its place.
        val good = attempt(::knownKey) ?: newKey()
        home.write(name, sealed(good, secret.encodeToByteArray()))
    }

    private fun knownKey(): ByteArray? = key ?: keeper.load()?.also { key = it }

    private fun newKey() = ByteArray(32).also(SecureRandom()::nextBytes).also {
        keeper.save(it)
        key = it
    }

    companion object {
        private const val FILE = "sync.secret"
        private const val CONNECTING = "connecting.secret"
        internal val FILES = listOf(FILE, CONNECTING)
    }
}

private const val ALGORITHM = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/** [plain] encrypted with [key]. [about] is not kept, but has to be the same to open it. */
fun sealed(key: ByteArray, plain: ByteArray, about: String = ""): ByteArray {
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
    cipher.updateAAD(about.encodeToByteArray())
    return cipher.iv + cipher.doFinal(plain)
}

/** Throws [java.security.GeneralSecurityException] if the key is another one or anything has changed. */
fun unsealed(key: ByteArray, sealed: ByteArray, about: String = ""): ByteArray {
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
    cipher.updateAAD(about.encodeToByteArray())
    return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
}

/** What [work] gives, or null if this system cannot do it. */
fun <T> attempt(work: () -> T): T? = try {
    work()
} catch (e: Exception) {
    println("Not possible here: $e")
    null
} catch (e: LinkageError) {
    // A library that is not installed.
    println("Not possible here: $e")
    null
}

/** Keeps a key in [file], protected by Windows, or in the keyring of Linux with this [name]. */
fun systemKeeper(home: Home, file: String, name: String): KeyKeeper =
    if (isWindows) WindowsKey(home, file) else KeyringOrFile(Keyring(name), FileKey(home, file))

/** Only the same user of the same Windows can open it. */
class WindowsKey(private val home: Home, name: String) : KeyKeeper {
    private val file = home.file(name)
    override fun load() = if (file.exists()) Crypt32Util.cryptUnprotectData(file.readBytes()) else null
    override fun save(key: ByteArray) = home.write(file.name, Crypt32Util.cryptProtectData(key))
    override fun delete() {
        file.delete()
    }
}

/** Without a keyring, the key is only as safe as the user's own files. */
class FileKey(private val home: Home, name: String) : KeyKeeper {
    private val file = home.file(name)
    val exists get() = file.exists()
    override fun load() = if (file.exists()) file.readBytes() else null
    override fun save(key: ByteArray) = home.write(file.name, key)
    override fun delete() {
        file.delete()
    }
}

class KeyringOrFile(private val keyring: KeyKeeper, private val file: FileKey) : KeyKeeper {
    val isInFile get() = file.exists

    override fun load(): ByteArray? = file.load() ?: keyring.load()

    /**
     * For a keyring that came after the key was put in the file. One that is closed or not made yet waits
     * for another time, because it would ask for a password without the person knowing why.
     */
    fun moveToKeyring() {
        val key = file.load() ?: return
        // Not having any is the usual reason for the file, so it is not worth a line each time.
        if (!runCatching { keyring.isOpen }.getOrDefault(false)) return
        save(key)
        println(if (isInFile) "The keyring has not taken the key" else "The key is now in the keyring")
    }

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

    override val isOpen: Boolean
        get() {
            val library = LibSecret.library
            val service = call { library.secret_service_get_sync(0, null, it) } ?: return false
            try {
                // Null if there is no keyring yet, only the program for them.
                val collection = call { library.secret_collection_for_alias_sync(service, "default", 0, null, it) } ?: return false
                return !library.secret_collection_get_locked(collection).also { library.g_object_unref(collection) }
            } finally {
                library.g_object_unref(service)
            }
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
    fun secret_service_get_sync(flags: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun secret_collection_for_alias_sync(service: Pointer, alias: String, flags: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun secret_collection_get_locked(collection: Pointer): Boolean
    fun g_object_unref(thing: Pointer)

    /** It lasts as long as the program: GLib crashes if it is unloaded and loaded again. */
    companion object {
        private const val RTLD_LAZY = 0x1
        private const val RTLD_NODELETE = 0x1000

        val library: LibSecret by lazy {
            findTheSession()
            Native.load(
                "libsecret-1.so.0", LibSecret::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8", Library.OPTION_OPEN_FLAGS to (RTLD_LAZY or RTLD_NODELETE)),
            )
        }

        /**
         * Those that start the assistant may not tell it where the session of the person is, and then the
         * keyring is not found. This is where it has always been since there is systemd.
         */
        private fun findTheSession() {
            if (System.getenv("DBUS_SESSION_BUS_ADDRESS") != null || System.getenv("XDG_RUNTIME_DIR") != null) return
            attempt {
                val bus = "/run/user/${Function.getFunction("c", "getuid").invokeInt(emptyArray())}/bus"
                if (File(bus).exists()) Function.getFunction("c", "setenv").invokeInt(arrayOf<Any>("DBUS_SESSION_BUS_ADDRESS", "unix:path=$bus", 1))
            }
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
