// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

/**
 * Which app this is. The one for trying things is installed beside the real one, with data of its own, and nothing
 * that it leaves on the server or answers to is called the same, so that it cannot reach what the other keeps there.
 * See docs/trial.md.
 */
object Edition {
    var isTrial = false
        private set

    /** What the app calls whatever it makes on a server, and how the names of the rest of its folders begin. */
    val name get() = if (isTrial) "Urdimbre-debug" else "Urdimbre"

    /** What comes before the :// of its links. */
    val linkScheme get() = if (isTrial) "urdimbre-debug" else "urdimbre"

    /** The address of its list in Nextcloud Tasks. */
    val taskList get() = if (isTrial) "urdimbre-debug-tasks" else "urdimbre-tasks"

    /** Said once, before anything else begins. */
    fun set(isTrial: Boolean) {
        this.isTrial = isTrial
    }

    /** Whether this app may keep things in [folder] of a server. The one for trying things only in its own. */
    fun mayUse(folder: String) = !isTrial || folder.trim().trim('/').substringAfterLast('/').startsWith(name, ignoreCase = true)

    /** [folder], or one of its own inside it if this app may not use that one. */
    fun allowed(folder: String) = if (mayUse(folder)) folder else listOf(folder.trim().trim('/'), name).filter { it.isNotEmpty() }.joinToString("/")
}
