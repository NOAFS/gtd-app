// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.tasks.SharedTasks
import gtd.tasks.Sharing
import gtd.ui.TasksControl
import gtd.ui.TasksView
import gtd.sync.Problem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Joins the screens with [tasks], whose calls block. As the one of Android. */
class NextcloudTasks(private val tasks: SharedTasks) : TasksControl {
    override var view by mutableStateOf(read())
        private set

    private fun read(): TasksView {
        val sharing = tasks.sharing
        return TasksView(tasks.isPossible, sharing != null, sharing?.privateAreas.orEmpty(), sharing?.withNotes == true, tasks.problem)
    }

    /** After connecting or disconnecting the folder. */
    fun refresh() {
        view = read()
    }

    /** Not for the main thread. Does nothing if it is off. */
    fun update() {
        tasks.update()
        refresh()
    }

    /** Not for the main thread. */
    fun stopNow(): Problem? = tasks.stop().also { refresh() }

    /** The list stays in the server. */
    fun forget() {
        tasks.forget()
        refresh()
    }

    override suspend fun share(privateAreas: Set<String>, withNotes: Boolean) = withContext(Dispatchers.IO) {
        tasks.share(Sharing(privateAreas, withNotes), "Urdimbre").also { refresh() }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }
}
