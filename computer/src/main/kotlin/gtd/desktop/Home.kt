// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.UUID

val isWindows = System.getProperty("os.name").startsWith("Windows")

/** The folder with everything that this computer keeps. Only its user can read it. */
class Home @JvmOverloads constructor(val folder: File, /** Where the database is. */ val data: File = File(folder, "data")) {
    private val isPosix = "posix" in folder.toPath().fileSystem.supportedFileAttributeViews()

    init {
        Files.createDirectories(folder.toPath())
        if (isPosix) Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("rwx------"))
    }

    fun file(name: String) = File(folder, name)

    /** It is never half written, and nobody else can read it, not even for a moment. */
    fun write(name: String, bytes: ByteArray) {
        val new = file("$name.new").toPath()
        Files.deleteIfExists(new)
        if (isPosix) Files.createFile(new, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        FileChannel.open(new, CREATE, WRITE, TRUNCATE_EXISTING).use {
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) it.write(buffer)
            it.force(true)
        }
        replace(new, file(name).toPath())
    }

    /** On Windows, an antivirus or a backup may have the old file open for a moment. */
    private fun replace(new: Path, old: Path) {
        repeat(10) {
            try {
                Files.move(new, old, ATOMIC_MOVE, REPLACE_EXISTING)
                return
            } catch (e: java.nio.file.FileSystemException) {
                if (!isWindows) throw e
                Thread.sleep(50)
            }
        }
        Files.move(new, old, REPLACE_EXISTING)
    }

    /**
     * Different on each computer, even if the folder is copied from one to another: two devices with
     * the same name would mix up their changes.
     */
    fun installation(): String {
        val file = file("installation")
        if (!file.exists()) write(file.name, UUID.randomUUID().toString().encodeToByteArray())
        val digest = MessageDigest.getInstance("SHA-256").digest("${file.readText()} ${computer()}".encodeToByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun computer(): String = if (isWindows) {
        Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, "SOFTWARE\\Microsoft\\Cryptography", "MachineGuid", WinNT.KEY_WOW64_64KEY)
    } else {
        listOf("/etc/machine-id", "/var/lib/dbus/machine-id").map(::File).firstOrNull { it.canRead() }?.readText()?.trim().orEmpty()
    }

    companion object {
        /** URDIMBRE_HOME is for tests, and for whoever wants the data somewhere else. */
        fun usual(): Home {
            System.getenv("URDIMBRE_HOME")?.ifEmpty { null }?.let { return Home(File(it)) }
            val user = System.getProperty("user.home")
            val base = when {
                // Not the roaming one: Windows would copy a database in use from one computer to another.
                isWindows -> System.getenv("LOCALAPPDATA") ?: "$user/AppData/Local"
                System.getProperty("os.name").startsWith("Mac") -> "$user/Library/Application Support"
                else -> System.getenv("XDG_DATA_HOME")?.ifEmpty { null } ?: "$user/.local/share"
            }
            return Home(File(base, "urdimbre"))
        }
    }
}
