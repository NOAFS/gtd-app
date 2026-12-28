// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.sync.CopyPlan
import gtd.sync.PeriodicCopies
import gtd.sync.Problem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Joins the screens with [copies], whose calls block and so go in [io]. The calls give what went wrong, or null. */
class CopiesControl(
    private val copies: PeriodicCopies,
    private val io: CoroutineDispatcher,
    /** What is chosen has changed. Null if it was turned off. */
    private val onChange: (CopyPlan?) -> Unit = {},
) {
    /** Readable from the screens, which follow its changes. */
    var view by mutableStateOf(copies.status)
        private set

    private fun refresh() {
        val before = view.plan
        view = copies.status
        if (view.plan != before) onChange(view.plan)
    }

    /** Makes a copy if it is time. Not for the main thread. */
    fun update() {
        copies.update()
        refresh()
    }

    private suspend fun <T> working(work: () -> T): T = withContext(io) { work().also { refresh() } }

    /** Turns them on, or changes their password for those to come. */
    suspend fun turnOn(plan: CopyPlan, password: String): Problem? = working { copies.turnOn(plan, password) }

    /** Only while they are on. */
    suspend fun change(plan: CopyPlan): Problem? = working { copies.change(plan) }

    suspend fun copyNow(): Problem? = working { copies.copyNow() }

    /** The copies stay where they are. */
    suspend fun stop() = working { copies.stop() }
}
