// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.sync.Account
import gtd.sync.Connection
import gtd.sync.NextcloudLogin
import gtd.sync.Passwords
import gtd.sync.PostQuantum
import gtd.sync.Problem
import gtd.sync.Sync
import gtd.sync.SyncException
import gtd.sync.SyncResult
import gtd.sync.SyncStatus
import gtd.ui.Connecting
import gtd.ui.Language
import gtd.ui.SyncControl
import gtd.ui.SyncView
import gtd.ui.t
import java.net.URI
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Joins the screens with [sync] and [connection], whose calls block. As the one of Android, without the record for other programs. */
class ServerSync(private val sync: Sync, private val tasks: NextcloudTasks, private val connection: Connection, private val requireHttps: Boolean = true) : SyncControl {
    override var view by mutableStateOf(viewOf(sync.status, halfway()))
        private set

    /** Only one at a time asks the server whether the person has accepted. */
    private var isAsking = false

    /** The folder is the one that the person said, even if there is nothing in it. */
    private var isChosen = false

    init {
        sync.onStatus = { view = viewOf(it, view.connecting) }
    }

    private fun halfway(): Connecting? = when {
        connection.isWaiting -> Connecting(isWaiting = true)
        else -> connection.account?.let { Connecting(isWaiting = false, folder = it.folder) }
    }

    private fun viewOf(status: SyncStatus, connecting: Connecting?) = SyncView(
        status.account?.let { account ->
            val host = runCatching { URI(account.server).host }.getOrNull() ?: account.server
            t("${account.user} en $host", "${account.user} at $host")
        },
        status.running, status.lastSuccess, status.problem, status.account?.folder.orEmpty(), status.oldFolder, connecting,
        PostQuantum.isConnected,
    )

    private fun show(connecting: Connecting?) {
        view = view.copy(connecting = connecting)
    }

    /** What nobody expected must not close the program: it is said, and kept in the log. */
    private suspend fun <T> blocking(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: SyncException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw failed(e)
        } catch (e: OutOfMemoryError) {
            throw failed(e)
        }
    }

    private fun failed(e: Throwable): SyncException {
        println("Something unexpected failed: ${e.stackTraceToString()}")
        return SyncException(Problem.PhoneFailed(e.javaClass.simpleName), e)
    }

    private suspend fun trying(block: () -> SyncResult): SyncResult = try {
        blocking(block)
    } catch (e: SyncException) {
        SyncResult(0, 0, e.problem)
    }

    override suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit) {
        val login = blocking { NextcloudLogin.start(address, "Urdimbre (${computerName()})", requireHttps).also(connection::begin) }
        isChosen = false
        show(halfway())
        openBrowser(login.browserUrl)
        waitForBrowser()
    }

    override fun openBrowserAgain(openBrowser: (String) -> Unit) {
        connection.browserUrl?.let(openBrowser)
    }

    private suspend fun waitForBrowser() {
        if (isAsking) return
        isAsking = true
        try {
            while (connection.isWaiting) {
                try {
                    if (blocking { connection.ask(view.folder.ifEmpty { Sync.OWN_FOLDER }) } != null) break
                    show(halfway())
                } catch (e: SyncException) {
                    show(halfway()?.copy(problem = e.problem.takeIf { it != Problem.Offline }))
                }
                delay(2.seconds)
            }
        } finally {
            isAsking = false
        }
        look()
    }

    override suspend fun connect(address: String, user: String, password: String, folder: String) {
        val account = Account(address.trim(), user.trim(), password, folder.trim().trim('/'))
        blocking { sync.hasData(account).getOrThrow() }
        blocking { connection.begin(account) }
        isChosen = account.folder != Sync.OWN_FOLDER
        look()
    }

    override suspend fun resume() = if (connection.isWaiting) waitForBrowser() else look()

    /** Looks at what there is in the folder just connected. */
    private suspend fun look() {
        val account = connection.account ?: return show(null)
        val before = Connecting(isWaiting = false, folder = account.folder)
        show(before)
        try {
            if (blocking { sync.hasData(account).getOrThrow() }) return found(account, hasData = true)
            val other = if (mayBeElsewhere(account)) blocking { sync.find(account).getOrThrow() } else null
            // The person may have chosen or cancelled meanwhile.
            if (connection.account != account) return
            if (other == null) return found(account, hasData = false)
            blocking { connection.choose(other) }
            found(account.copy(folder = other), hasData = true)
        } catch (e: SyncException) {
            show(before.copy(problem = e.problem))
        }
    }

    /** Whoever moved the data on the phone does not have to look for them here. */
    private fun mayBeElsewhere(account: Account) = !isChosen && (account.folder == Sync.OWN_FOLDER || sync.status.problem == Problem.Moved)

    private suspend fun found(account: Account, hasData: Boolean) {
        // Only the password of the server had changed.
        if (hasData && blocking { sync.isSameFolder(account) }) {
            trying { sync.reconnect(account) }
            blocking { connection.end() }
            return show(null)
        }
        show(Connecting(isWaiting = false, folder = account.folder, hasData = hasData))
    }

    override fun cancelConnecting() {
        connection.end()
        show(null)
    }

    override suspend fun folders(path: String): List<String> =
        blocking { sync.folders(connection.account ?: sync.account ?: throw SyncException(Problem.NothingToJoin), path).getOrThrow() }

    override suspend fun chooseFolder(path: String) {
        val account = connection.account ?: return
        isChosen = true
        try {
            blocking { connection.choose(sync.locate(account, path).getOrThrow()) }
        } catch (e: SyncException) {
            return show(view.connecting?.copy(problem = e.problem))
        }
        look()
    }

    override suspend fun start(password: String) = trying {
        val account = checkNotNull(connection.account) { "Nothing has been connected" }
        val result = if (view.connecting?.hasData == true) sync.join(account, password) else sync.create(account, password)
        if (result.problem == null || sync.account == account) connection.end()
        tasks.refresh()
        result
    }.also { show(halfway()?.copy(hasData = view.connecting?.hasData)) }

    override suspend fun moveTo(path: String) = trying {
        val account = sync.account ?: throw SyncException(Problem.NothingToJoin)
        sync.moveTo(sync.locate(account, path).getOrThrow())
    }

    override suspend fun deleteOldFolder() = trying { sync.deleteOldFolders() }
    override suspend fun sync() = trying { sync.sync().also { tasks.update() } }
    override suspend fun isPassword(password: String) = blocking { sync.isPassword(password) }
    override suspend fun changePassword(password: String) = trying { sync.changePassword(password) }
    override suspend fun enterNewPassword(password: String) = trying { sync.enterNewPassword(password) }

    override suspend fun disconnect(leavingTheTasks: Boolean): Problem? = blocking {
        connection.end()
        // Without the account, nobody could take away the list that is there without encryption.
        if (leavingTheTasks) tasks.forget() else tasks.stopNow()?.let { return@blocking it }
        sync.disconnect()
        tasks.refresh()
        null
    }

    override fun suggestPassword() = Passwords.suggest(if (Language.isSpanish) "es" else "en")
    override fun isAcceptable(password: String) = Passwords.isAcceptable(password)
    override fun writeCopy(password: String) = sync.writeCopy(password)
    override suspend fun readCopy(password: String, bytes: ByteArray) = trying { sync.readCopy(password, bytes) }
}

/** What Nextcloud will show in its list of devices, so that the person can tell this one. */
private fun computerName(): String {
    val name = System.getenv("COMPUTERNAME") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
    return listOfNotNull(if (isWindows) "Windows" else System.getProperty("os.name"), name).joinToString(" ")
}
