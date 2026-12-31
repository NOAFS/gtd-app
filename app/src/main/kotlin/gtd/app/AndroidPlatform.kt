// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import gtd.sync.CopyPlace
import gtd.sync.SyncException
import gtd.sync.ask
import gtd.ui.CopiesControl
import gtd.ui.DaysControl
import gtd.ui.FetchException
import gtd.ui.GameControl
import gtd.ui.LanguageControl
import gtd.ui.Platform
import gtd.ui.Reminders
import gtd.ui.SyncControl
import gtd.ui.TasksControl
import gtd.ui.WidgetControl
import gtd.ui.ZoomControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AndroidPlatform(
    private val context: Context,
    override val sync: SyncControl?,
    override val tasks: TasksControl?,
    override val days: DaysControl?,
    override val copies: CopiesControl,
    override val game: GameControl,
    override val reminders: Reminders,
    override val language: LanguageControl,
    override val zoom: ZoomControl,
    override val widgets: WidgetControl,
    override val lock: AndroidLock,
) : Platform {
    override val calendar = AndroidCalendar(context)
    override val icon = PhoneIcon(context)
    override val version: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    @Composable
    override fun rememberFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        val launcher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
            scope.launch {
                onPicked(
                    withContext(Dispatchers.IO) {
                        runCatching { uri?.let(context.contentResolver::openInputStream)?.use { it.readBytes() } }.getOrNull()
                    },
                )
            }
        }
        return {
            lock.waitForAnswer()
            launcher.launch(arrayOf("*/*"))
        }
    }

    @Composable
    override fun rememberFileSaver(onSaved: (Boolean) -> Unit): (String, () -> ByteArray) -> Unit {
        val scope = rememberCoroutineScope()
        var content by remember { mutableStateOf<(() -> ByteArray)?>(null) }
        val launcher = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            val write = content
            content = null
            if (uri != null) scope.launch {
                onSaved(
                    // If Android closed the app while choosing, there is nothing to write and it has to be said.
                    write != null && withContext(Dispatchers.IO) {
                        runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(write()) } }.isSuccess
                    },
                )
            }
        }
        return { name, bytes ->
            content = bytes
            lock.waitForAnswer()
            launcher.launch(name)
        }
    }

    @Composable
    override fun rememberFolderPicker(onPicked: (CopyPlace.Device?) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        val launcher = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
            if (uri != null) scope.launch { onPicked(withContext(Dispatchers.IO) { PhoneFolder.accept(context, uri) }) }
        }
        return {
            lock.waitForAnswer()
            launcher.launch(null)
        }
    }

    override val canHideInRecents = SDK_INT >= TIRAMISU

    override val keepsClosings = true
    override suspend fun closings() = withContext(Dispatchers.IO) { Closings.read(context) }

    override fun license(file: String): String = context.assets.open("licenses/$file.txt").use { it.readBytes().decodeToString() }

    override fun copy(text: String) =
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(text, text))

    override fun copySecret(text: String) {
        val clip = ClipData.newPlainText(null, text)
        // The name of ClipDescription.EXTRA_IS_SENSITIVE, which older versions do not have and do not mind.
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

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
