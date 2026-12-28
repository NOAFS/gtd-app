// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import gtd.sync.UPLOADING
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** A folder of this computer, or of a disk connected to it, in which the program leaves files. */
class ComputerFolder(private val folder: File) : RemoteFolder {
    override val serverTime: Long? = null

    override fun list(path: String): List<RemoteFile> {
        require(path.isEmpty())
        // The disk may not be connected. Making the folder would leave the copies where nobody expects them.
        val files = folder.listFiles() ?: throw SyncException(Problem.AccessDenied)
        return files.map { RemoteFile(it.name, it.isDirectory, it.length(), it.lastModified()) }
    }

    private fun file(name: String) = File(folder, name).also { require(it.parentFile == folder) }

    override fun get(path: String): ByteArray? = trying { file(path).takeIf { it.isFile }?.readBytes() }

    override fun create(path: String, bytes: ByteArray): Boolean {
        if (file(path).exists()) return false
        replace(path, bytes)
        return true
    }

    override fun replace(path: String, bytes: ByteArray) = trying {
        val unfinished = file(path + UPLOADING)
        try {
            unfinished.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(unfinished.toPath(), file(path).toPath(), REPLACE_EXISTING)
        } catch (e: IOException) {
            unfinished.delete()
            throw e
        }
        Unit
    }

    override fun delete(path: String) = trying {
        Files.deleteIfExists(file(path).toPath())
        Unit
    }

    override fun makeFolder(path: String) {
        list(path)
    }

    override fun deleteIfEmpty() = Unit

    private fun <T> trying(work: () -> T): T = try {
        work()
    } catch (e: IOException) {
        println("The folder does not answer: $e")
        val isFull = folder.isDirectory && runCatching { Files.getFileStore(folder.toPath()).usableSpace < MARGIN }.getOrDefault(false)
        throw SyncException(if (isFull) Problem.NoSpace else Problem.AccessDenied, e)
    }

    private companion object {
        /** With less than this, what fails is the space. Systems say it each in its own words. */
        const val MARGIN = 1L shl 20
    }
}
