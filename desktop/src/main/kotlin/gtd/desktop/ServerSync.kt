// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.sync.Account
import gtd.sync.NextcloudLogin
import gtd.sync.Passwords
import gtd.sync.Problem
import gtd.sync.Sync
import gtd.sync.SyncException
import gtd.sync.SyncStatus
import gtd.ui.Language
import gtd.ui.SyncControl
import gtd.ui.SyncView
import gtd.ui.t
import java.net.URI
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Joins the screens with [sync], whose calls block. As the one of Android, without the list of tasks. */
class ServerSync(private val sync: Sync, private val background: Background, private val requireHttps: Boolean = true) : SyncControl {
    override var view by mutableStateOf(viewOf(sync.status))
        private set

    /** The folder just connected, until the password is entered. */
    private var connected: Account? = null

    init {
        sync.onStatus = { view = viewOf(it) }
    }

    private fun viewOf(status: SyncStatus) = SyncView(
        status.account?.let { account ->
            val host = runCatching { URI(account.server).host }.getOrNull() ?: account.server
            t("${account.user} en $host", "${account.user} at $host")
        },
        status.running, status.lastSuccess, status.problem,
    )

    private suspend fun <T> blocking(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    override suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit): Boolean {
        val login = blocking { NextcloudLogin.start(address, "Urdimbre (${computerName()})", requireHttps) }
        openBrowser(login.browserUrl)
        while (true) {
            delay(2.seconds)
            val account = try {
                blocking { login.finish(FOLDER) }
            } catch (e: SyncException) {
                if (e.problem != Problem.Offline) throw e
                null
            }
            if (account != null) return use(account)
        }
    }

    override suspend fun connect(address: String, user: String, password: String, folder: String) =
        use(Account(address.trim(), user.trim(), password, folder.trim().trim('/')))

    private suspend fun use(account: Account): Boolean = blocking { sync.hasData(account).getOrThrow() }.also { connected = account }

    override suspend fun start(password: String, hasData: Boolean) = blocking {
        val account = checkNotNull(connected) { "Nothing has been connected" }
        val result = if (hasData) sync.join(account, password) else sync.create(account, password)
        result
    }

    override suspend fun reconnect() = blocking { sync.reconnect(checkNotNull(connected) { "Nothing has been connected" }) }
    override suspend fun sync() = blocking { sync.sync() }
    override suspend fun changePassword(password: String) = blocking { sync.changePassword(password) }
    override suspend fun enterNewPassword(password: String) = blocking { sync.enterNewPassword(password) }

    override suspend fun disconnect(leavingTheTasks: Boolean): Problem? = blocking {
        sync.disconnect()
        null
    }

    override fun suggestPassword() = Passwords.suggest(if (Language.isSpanish) "es" else "en")
    override fun isAcceptable(password: String) = Passwords.isAcceptable(password)
    override fun writeCopy(password: String) = sync.writeCopy(password)
    override suspend fun readCopy(password: String, bytes: ByteArray) = blocking { sync.readCopy(password, bytes) }

    private companion object {
        const val FOLDER = "Urdimbre"
    }
}

/** What Nextcloud will show in its list of devices, so that the person can tell this one. */
private fun computerName(): String {
    val name = System.getenv("COMPUTERNAME") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
    return listOfNotNull(if (isWindows) "Windows" else System.getProperty("os.name"), name).joinToString(" ")
}
