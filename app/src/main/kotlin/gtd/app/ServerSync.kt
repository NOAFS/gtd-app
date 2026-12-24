// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.os.Build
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
import gtd.sync.android.Background
import gtd.ui.Language
import gtd.ui.SyncControl
import gtd.ui.SyncView
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URI
import kotlin.time.Duration.Companion.seconds

/** Joins the screens with [sync], whose calls block. */
class ServerSync(private val context: Context, private val sync: Sync, private val tasks: NextcloudTasks) : SyncControl {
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
        val login = blocking { NextcloudLogin.start(address, "Urdimbre (${Build.MANUFACTURER} ${Build.MODEL})") }
        openBrowser(login.browserUrl)
        while (true) {
            delay(2.seconds)
            val account = try {
                blocking { login.finish(FOLDER) }
            } catch (e: SyncException) {
                // With the browser in front, the system may leave this app without network for a while.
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
        if (sync.status.account != null) Background.start(context)
        tasks.refresh()
        result
    }

    override suspend fun reconnect() = blocking { sync.reconnect(checkNotNull(connected) { "Nothing has been connected" }) }

    override suspend fun sync() = blocking { sync.sync().also { tasks.update() } }
    override suspend fun changePassword(password: String) = blocking { sync.changePassword(password) }
    override suspend fun enterNewPassword(password: String) = blocking { sync.enterNewPassword(password) }
    override suspend fun disconnect(leavingTheTasks: Boolean): Problem? = blocking {
        // Without the account, nobody could take away the list that is there without encryption.
        if (leavingTheTasks) tasks.forget() else tasks.stopNow()?.let { return@blocking it }
        Background.stop(context)
        sync.disconnect()
        tasks.refresh()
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
