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
)

/**
 * What the synchronisation screen needs. The calls that connect throw SyncException, and the rest
 * give what went wrong in their result.
 */
interface SyncControl {
    /** Readable from the screens, which follow its changes. */
    val view: SyncView

    /** Connects through the browser, and waits until the person accepts there. Then as [connect]. */
    suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit): Boolean

    /** Checks the folder and remembers it for [start]. Returns whether it already has data. */
    suspend fun connect(address: String, user: String, password: String, folder: String): Boolean

    /** Begins to synchronise with the folder just connected. [password] is the one that encrypts. */
    suspend fun start(password: String, hasData: Boolean): SyncResult

    /** After [Problem.AccessDenied]: goes on with the folder just connected, without asking for the password. */
    suspend fun reconnect(): SyncResult

    suspend fun sync(): SyncResult
    suspend fun changePassword(password: String): SyncResult
    suspend fun enterNewPassword(password: String): SyncResult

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
