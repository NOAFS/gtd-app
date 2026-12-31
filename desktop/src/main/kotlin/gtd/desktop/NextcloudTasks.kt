// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.tasks.SharedTasks
import gtd.tasks.Sharing
import gtd.ui.TasksChoice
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
        // Whoever already had it on goes on sending only what they accepted.
        val choice = sharing?.run { TasksChoice(privateAreas, withRoutines, withSetAside, withNotes) } ?: TasksChoice()
        return TasksView(tasks.isPossible, sharing != null, choice, tasks.problem)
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

    override suspend fun share(choice: TasksChoice) = withContext(Dispatchers.IO) {
        tasks.share(choice.run { Sharing(privateAreas, withNotes, withRoutines, withSetAside) }, "Urdimbre").also { refresh() }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }
}
