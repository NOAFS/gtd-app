// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.DaysChoice
import gtd.sync.AgeCrypto
import gtd.sync.Passwords
import gtd.sync.Problem
import gtd.tasks.DaysKey
import gtd.tasks.SharedDays
import gtd.ui.DaysControl
import gtd.ui.DaysView
import gtd.ui.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Joins the screens with [days], whose calls block. */
class ServerDays(private val days: SharedDays) : DaysControl {
    private val crypto = AgeCrypto()

    override var view by mutableStateOf(read())
        private set

    private fun read() = DaysView(days.isPossible, days.isOn, days.choice, days.hasPassword, days.problem, days.writtenAt)

    /** After connecting or disconnecting the folder. */
    fun refresh() {
        view = read()
    }

    /** Not for the main thread. Does nothing if it is off. */
    fun update() {
        days.update()
        refresh()
    }

    /** Not for the main thread. */
    fun stopNow(): Problem? = days.stop().also { refresh() }

    /** The files stay in the server. */
    fun forget() {
        days.forget()
        refresh()
    }

    override fun suggestPassword() = Passwords.suggest(if (Language.isSpanish) "es" else "en")
    override fun isAcceptable(password: String) = Passwords.isAcceptable(password)

    override suspend fun share(choice: DaysChoice, password: String?) = withContext(Dispatchers.IO) {
        val key = password?.let { crypto.newKey().let { key -> DaysKey(crypto.publicHalf(key), crypto.lockKey(key, password)) } }
        days.share(choice, key).also { refresh() }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }
}
