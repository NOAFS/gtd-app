// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import gtd.sync.CopyPlace

/** What each system does in its own way. */
interface Platform {
    val version: String

    /** Null where it is not possible. */
    val sync: SyncControl?

    /** Null where it is not possible. */
    val tasks: TasksControl? get() = null

    /** Null where it is not possible. */
    val days: DaysControl? get() = null

    /** Null where it is not possible. */
    val copies: CopiesControl? get() = null

    /** Null where it is not possible. */
    val game: GameControl? get() = null

    /** Null where it is not possible. */
    val calendar: PhoneCalendar?

    /** Null where it is not possible. */
    val reminders: Reminders?

    /** Null where it is not possible. */
    val language: LanguageControl? get() = null

    /** Null where it is not possible. */
    val zoom: ZoomControl? get() = null

    /** Null where it is not possible. */
    val icon: IconControl? get() = null

    /** Null where it is not possible. */
    val widgets: WidgetControl? get() = null

    /** Null where something else takes care of new versions, such as F-Droid. */
    val updates: UpdatesControl? get() = null

    /** Null where it is not possible. */
    val lock: StartLock? get() = null

    /** Whether the system can keep what the app shows out of the list of recent apps. */
    val canHideInRecents: Boolean get() = false

    /** Lets the person choose a file and gives its content, or null if none was chosen. */
    @Composable fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit

    /** Lets the person choose where to save, and calls [content] only then. */
    @Composable fun rememberFileSaver(onSaved: (Boolean) -> Unit): (name: String, content: () -> ByteArray) -> Unit

    /** Lets the person choose a folder where the app will be able to write from then on. Gives null if it cannot, and nothing if none was chosen. */
    @Composable fun rememberFolderPicker(onPicked: (CopyPlace.Device?) -> Unit): () -> Unit = {}

    /** Whether it is known when the app closed by itself. */
    val keepsClosings: Boolean get() = false

    /** When the app closed by itself, and why, the latest first. */
    suspend fun closings(): List<Closing> = emptyList()

    /** One of the files with licences that come with the app. */
    fun license(file: String): String

    /** Leaves [text] ready to be pasted. */
    fun copy(text: String)

    /** The same, asking the system not to show it. */
    fun copySecret(text: String) = copy(text)

    /** What the web address answers, using [token] to identify oneself. Throws [FetchException]. */
    suspend fun fetch(url: String, token: String): String

    companion object {
        val None: Platform = Bare()
    }

    /** For tests and previews. */
    open class Bare : Platform {
        override val version = "test"
        override val sync: SyncControl? = null
        override val calendar: PhoneCalendar? = null
        override val reminders: Reminders? = null
        @Composable override fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit = {}
        @Composable override fun rememberFileSaver(onSaved: (Boolean) -> Unit): (String, () -> ByteArray) -> Unit = { _, _ -> }
        override fun license(file: String) = file
        override fun copy(text: String) = Unit
        override suspend fun fetch(url: String, token: String): String = throw FetchException(null)
    }
}

/** Tells when there is a new version. It does not download or change anything. */
interface UpdatesControl {
    val isOn: Boolean

    /** The number of a version later than this one, or null if none is known. */
    val newer: String?

    /** Where [newer] can be downloaded. */
    val page: String

    fun turn(on: Boolean)
}

/** [code] is what the server answered, or null if there was no answer. */
class FetchException(val code: Int?, cause: Throwable? = null) : Exception("Answer: $code", cause)

/** [time] is in milliseconds since 1970, and [details] are for whoever has to put it right. */
data class Closing(val time: Long, val what: String, val details: String)
