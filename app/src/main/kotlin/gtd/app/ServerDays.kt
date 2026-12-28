// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.DaySharing
import gtd.sync.AgeCrypto
import gtd.sync.Problem
import gtd.tasks.SharedDays
import gtd.ui.DaysControl
import gtd.ui.DaysEncryption
import gtd.ui.DaysView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Joins the screens with [days], whose calls block. */
class ServerDays(private val days: SharedDays) : DaysControl {
    private val crypto = AgeCrypto()

    override var view by mutableStateOf(read())
        private set

    private fun read() = DaysView(days.isPossible, days.sharing, days.folder, days.problem, days.writtenAt, days.days, days.publicHalf != null)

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

    override suspend fun newKey(): String = withContext(Dispatchers.Default) { crypto.newKey() }

    override suspend fun share(sharing: DaySharing, folder: String, days: Int, encryption: DaysEncryption) = withContext(Dispatchers.IO) {
        val publicHalf = when (encryption) {
            DaysEncryption.None -> null
            // If it were missing, they would leave without encryption and nobody would know.
            DaysEncryption.SameKey -> checkNotNull(this@ServerDays.days.publicHalf)
            is DaysEncryption.NewKey -> crypto.publicHalf(encryption.key)
        }
        this@ServerDays.days.share(sharing, folder, days, publicHalf).also { refresh() }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }
}
