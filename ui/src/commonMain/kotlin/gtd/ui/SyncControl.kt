// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.sync.Problem
import gtd.sync.SyncResult

data class SyncView(
    /** Where it synchronises, such as «ana en nube.example.org», or null if it does not. */
    val place: String? = null,
    val running: Boolean = false,
    /** Last time everything was up to date, in milliseconds since 1970. */
    val lastSuccess: Long? = null,
    val problem: Problem? = null,
    /** The folder where the data are, inside the user's files. */
    val folder: String = "",
    /** The folder where they were, if some other device may still be using it. */
    val oldFolder: String? = null,
    /** A connection that is halfway, even if the app was closed meanwhile. */
    val connecting: Connecting? = null,
    /** Whether the key of the data also resists a quantum computer. */
    val isKeyPostQuantum: Boolean = true,
    /** The same of the connection. Null if it is not known yet. */
    val isConnectionPostQuantum: Boolean? = null,
)

data class Connecting(
    /** The person still has to accept in the browser. */
    val isWaiting: Boolean,
    val folder: String = "",
    /** Whether the folder already has data. Null if it is not known yet. */
    val hasData: Boolean? = null,
    val problem: Problem? = null,
)

/**
 * What the synchronisation screen needs. The calls that connect throw SyncException, and the rest
 * give what went wrong in their result.
 */
interface SyncControl {
    /** Readable from the screens, which follow its changes. */
    val view: SyncView

    /**
     * Connects through the browser. It returns when the person has accepted there, and what comes
     * next is in [SyncView.connecting]. If there was already a connection, it goes on with the
     * folder it had and nothing else is needed.
     */
    suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit)

    /** The same, with a user and a password. */
    suspend fun connect(address: String, user: String, password: String, folder: String)

    /** Goes on with what was halfway. What goes wrong is in [SyncView.connecting]. */
    suspend fun resume()

    /** Opens the page of the browser again, if it is what is being waited for. */
    fun openBrowserAgain(openBrowser: (String) -> Unit)
    fun cancelConnecting()

    /** The folders inside [path], of the account in use or the one being connected. */
    suspend fun folders(path: String): List<String>

    /** While connecting: the data will be in [path], or in a folder of the app inside it. */
    suspend fun chooseFolder(path: String)

    /** Begins to synchronise with the folder just connected. [password] is the one that encrypts. */
    suspend fun start(password: String): SyncResult

    /** Takes the data to [path], or to a folder of the app inside it. The other devices follow. */
    suspend fun moveTo(path: String): SyncResult

    /** Deletes the folder where the data were, without waiting for the other devices. */
    suspend fun deleteOldFolder(): SyncResult

    suspend fun sync(): SyncResult
    suspend fun changePassword(password: String): SyncResult
    suspend fun enterNewPassword(password: String): SyncResult

    /** Changes the key for a post-quantum one. [password] is the one in use, and stays the same. */
    suspend fun renewKey(password: String): SyncResult

    /**
     * First it deletes the list of tasks that is in the server without encryption. If it cannot, it
     * gives what went wrong and goes on connected, unless it is asked for [leavingTheTasks] there.
     */
    suspend fun disconnect(leavingTheTasks: Boolean = false): Problem?

    fun suggestPassword(): String
    fun isAcceptable(password: String): Boolean

    fun writeCopy(password: String): ByteArray
    suspend fun readCopy(password: String, bytes: ByteArray): SyncResult
}
