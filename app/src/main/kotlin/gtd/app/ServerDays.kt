// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.DaySharing
import gtd.sync.Problem
import gtd.tasks.SharedDays
import gtd.ui.DaysControl
import gtd.ui.DaysView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Joins the screens with [days], whose calls block. */
class ServerDays(private val days: SharedDays) : DaysControl {
    override var view by mutableStateOf(read())
        private set

    private fun read() = DaysView(days.isPossible, days.sharing, days.folder, days.problem, days.writtenAt)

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

    override suspend fun share(sharing: DaySharing, folder: String) = withContext(Dispatchers.IO) {
        days.share(sharing, folder).also { refresh() }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }
}
