// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import gtd.sync.SyncException
import gtd.sync.ask
import gtd.ui.FetchException
import gtd.ui.LanguageControl
import gtd.ui.Platform
import gtd.ui.PhoneCalendar
import gtd.ui.Reminders
import gtd.ui.StartLock
import gtd.ui.SyncControl
import gtd.ui.t
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import javax.swing.SwingUtilities
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun resource(name: String): String =
    DesktopPlatform::class.java.classLoader.getResourceAsStream(name)!!.use { it.readBytes().decodeToString() }

val appVersion: String by lazy { resource("version.txt").trim() }

class DesktopPlatform(override val sync: SyncControl?, override val language: LanguageControl, override val updates: Updates, override val lock: StartLock, private val window: () -> Frame?) : Platform {
    override val version = "$appVersion (${if (isWindows) "Windows" else System.getProperty("os.name")})"

    // Not in this first version. The phone already reminds, and shows its own calendar.
    override val calendar: PhoneCalendar? = null
    override val reminders: Reminders? = null

    /** Outside the turn of the screens, so that they are still drawn while the person chooses. */
    private suspend fun choose(title: String, mode: Int, name: String?): File? = suspendCoroutine { waiting ->
        SwingUtilities.invokeLater {
            val dialog = FileDialog(window(), title, mode)
            dialog.file = name
            waiting.resumeWith(runCatching {
                dialog.isVisible = true
                dialog.file?.let { File(dialog.directory, it) }
            })
        }
    }

    @Composable
    override fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        return {
            scope.launch {
                val file = choose(t("Elegir un archivo", "Choose a file"), FileDialog.LOAD, null)
                onPicked(withContext(Dispatchers.IO) { runCatching { file?.readBytes() }.getOrNull() })
            }
        }
    }

    @Composable
    override fun rememberFileSaver(onSaved: (Boolean) -> Unit): (String, () -> ByteArray) -> Unit {
        val scope = rememberCoroutineScope()
        return { name, content ->
            scope.launch {
                val file = choose(t("Guardar", "Save"), FileDialog.SAVE, name)
                if (file != null) onSaved(withContext(Dispatchers.IO) { runCatching { file.writeBytes(content()) }.isSuccess })
            }
        }
    }

    override fun license(file: String): String =
        resource("licenses/$file.txt") + if (file == "others") "\n\n" + resource("licenses-desktop.txt") else ""

    override fun copy(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

    override suspend fun fetch(url: String, token: String): String = withContext(Dispatchers.IO) {
        val answer = try {
            ask(url, token)
        } catch (e: SyncException) {
            throw FetchException(null, e)
        }
        if (answer.code != 200) throw FetchException(answer.code)
        answer.text
    }
}
