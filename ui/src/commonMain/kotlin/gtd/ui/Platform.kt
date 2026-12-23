// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable

/** What each system does in its own way. */
interface Platform {
    val version: String

    /** Whether there is something to set up in [SyncScreen]. */
    val canSync: Boolean

    /** One line on how synchronisation is going, or null if there is nothing to say. */
    @Composable fun syncStatus(): String?

    @Composable fun SyncScreen(ui: Ui)

    /** Lets the person choose a file and gives its content, or null if none was chosen. */
    @Composable fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit

    /** Lets the person choose where to save, and calls [content] only then. */
    @Composable fun rememberFileSaver(onSaved: (Boolean) -> Unit): (name: String, content: () -> ByteArray) -> Unit

    /** What the web address answers, using [token] to identify oneself. Throws [FetchException]. */
    suspend fun fetch(url: String, token: String): String

    companion object {
        val None: Platform = Bare()
    }

    /** For tests and previews. */
    open class Bare : Platform {
        override val version = "test"
        override val canSync = false
        @Composable override fun syncStatus(): String? = null
        @Composable override fun SyncScreen(ui: Ui) = Unit
        @Composable override fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit = {}
        @Composable override fun rememberFileSaver(onSaved: (Boolean) -> Unit): (String, () -> ByteArray) -> Unit = { _, _ -> }
        override suspend fun fetch(url: String, token: String): String = throw FetchException(null)
    }
}

/** [code] is what the server answered, or null if there was no answer. */
class FetchException(val code: Int?, cause: Throwable? = null) : Exception("Answer: $code", cause)
