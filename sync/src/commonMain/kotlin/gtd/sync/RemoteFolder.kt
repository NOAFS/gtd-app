// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

/** [modified] is in milliseconds since 1970, or null if the server does not say. */
data class RemoteFile(val name: String, val isFolder: Boolean, val size: Long, val modified: Long?)

/**
 * The folder where phones leave their files. Paths are relative to it and use "/".
 * Everything here blocks, and throws [SyncException] when it cannot be done.
 */
interface RemoteFolder {
    /** What is inside [path], or null if it does not exist. */
    fun list(path: String = ""): List<RemoteFile>?

    /** The whole file, or null if it does not exist. */
    fun get(path: String): ByteArray?

    /**
     * Creates a file that appears complete or not at all. Never replaces one: returns false if it
     * already existed.
     */
    fun create(path: String, bytes: ByteArray): Boolean

    /** Creates a file, or puts these [bytes] in place of the ones it had. */
    fun replace(path: String, bytes: ByteArray) {
        delete(path)
        create(path, bytes)
    }

    /** Deletes a file, or a folder with what it has inside. It is fine if it does not exist. */
    fun delete(path: String)

    /** Creates the folder and those above it. It is fine if it already exists. */
    fun makeFolder(path: String = "")

    /** Deletes the whole folder, but only if there is nothing at all inside. */
    fun deleteIfEmpty()

    /** The server's clock at the last answer, or null if it is not known. */
    val serverTime: Long?
}

/** Ending of a file that is still being uploaded. */
const val UPLOADING = ".tmp"

/**
 * Whether [folder] can hold something that is not the data synchronised in [data]: neither that one nor inside it, where
 * it would be in the way. If those are at the top, any folder is beside them.
 */
fun isApart(folder: String, data: String): Boolean {
    fun names(path: String) = path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    val path = names(folder)
    val synchronised = names(data)
    return path.isNotEmpty() && path.none { it == "." || it == ".." } && (synchronised.isEmpty() || path.take(synchronised.size) != synchronised)
}
