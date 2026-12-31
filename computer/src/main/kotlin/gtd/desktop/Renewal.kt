// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.security.SecureRandom

/**
 * Changes the key of the data and encrypts them again, so that the one that somebody wrote on paper opens
 * nothing any more. Everything is made in a folder of its own and only then takes its place: if it is cut
 * off before that, nothing has changed, and if it is cut off afterwards, [finish] ends it.
 */
class Renewal(private val home: Home, private val door: DataKey) {
    private val folder = home.file("renewing")
    private val ready = File(folder, READY)

    /** To do when the program starts, before anything is opened. */
    fun finish() {
        if (!folder.exists()) return
        if (ready.exists()) {
            for (name in DesktopSecrets.FILES + DataKey.FILE + home.data.name) {
                val new = File(folder, name)
                if (!new.exists()) continue
                val old = home.file(name)
                if (old.exists()) move(old, File(folder, "$OLD$name"))
                move(new, old)
            }
            bringTheRest()
            Files.delete(ready.toPath())
        }
        folder.deleteRecursively()
    }

    /** What could not be encrypted again, such as damaged files. It stays as it was, with the old key. */
    private fun bringTheRest() {
        val old = File(folder, OLD + home.data.name)
        for (file in old.walkBottomUp().filter { it.isFile && !isOfTheDatabase(it, old) }.toList()) {
            val place = File(home.data, file.relativeTo(old).path)
            if (place.exists()) continue
            place.parentFile.mkdirs()
            move(file, place)
        }
    }

    /** Also its log, which is of no use beside another file. */
    private fun isOfTheDatabase(file: File, folder: File) = file.parentFile == folder && file.name.startsWith(EncryptedFiles.NAME)

    /**
     * Gives the new key, which is opened as the [present] one was: with [password], or without any if it is
     * null. Nobody can have the data open. If it throws, everything is as it was, unless [isHalfway].
     */
    fun renew(present: ByteArray, password: String?): ByteArray {
        check(door.open(password).contentEquals(present)) { "It is not opened like that" }
        finish()
        val new = ByteArray(DataKey.KEY_BYTES).also(SecureRandom()::nextBytes)
        try {
            val there = Home(folder)
            EncryptedDriver(present).gather(File(home.data, EncryptedFiles.NAME))
            for (file in listOf(File(home.data, EncryptedFiles.NAME)) + EncryptedFiles.copies(home.data)) {
                val target = File(there.data, file.relativeTo(home.data).path)
                target.parentFile.mkdirs()
                try {
                    file.copyTo(target)
                    EncryptedDriver(present).changeKey(target, new)
                } catch (e: Exception) {
                    // A copy that is damaged is no reason to stop, but the data are.
                    if (file.name == EncryptedFiles.NAME || EncryptedDriver(present).isWhole(file)) throw e
                    target.delete()
                }
            }
            for (name in DesktopSecrets.FILES) {
                val file = home.file(name)
                if (!file.exists()) continue
                // If it cannot be opened now, it could not be opened either way.
                val secret = attempt { unsealed(DerivedKey(present).load(), file.readBytes()) } ?: continue
                there.write(name, sealed(DerivedKey(new).load(), secret))
            }
            there.write(DataKey.FILE, door.contentFor(new, password))
            there.write(READY, ByteArray(0))
        } catch (e: Throwable) {
            if (!ready.exists()) folder.deleteRecursively()
            throw e
        }
        finish()
        return new
    }

    /** Whether some things have the new key and others the old one. [finish] has to be done again. */
    val isHalfway get() = ready.exists()

    /** On Windows, an antivirus or a backup may have a file open for a moment. */
    private fun move(from: File, to: File) {
        repeat(20) {
            try {
                Files.move(from.toPath(), to.toPath())
                return
            } catch (e: FileSystemException) {
                if (!isWindows) throw e
                Thread.sleep(100)
            }
        }
        Files.move(from.toPath(), to.toPath())
    }

    private companion object {
        const val READY = "ready"
        const val OLD = "old-"
    }
}
