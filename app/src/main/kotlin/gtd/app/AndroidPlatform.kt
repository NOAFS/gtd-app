// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import gtd.ui.DaysControl
import gtd.ui.FetchException
import gtd.ui.LanguageControl
import gtd.ui.Platform
import gtd.ui.Reminders
import gtd.ui.SyncControl
import gtd.ui.TasksControl
import gtd.ui.WidgetControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AndroidPlatform(
    private val context: Context,
    override val sync: SyncControl?,
    override val tasks: TasksControl?,
    override val days: DaysControl?,
    override val reminders: Reminders,
    override val language: LanguageControl,
    override val widgets: WidgetControl,
) : Platform {
    override val calendar = AndroidCalendar(context)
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
        return { launcher.launch(arrayOf("*/*")) }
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
            launcher.launch(name)
        }
    }

    override val keepsClosings = true
    override suspend fun closings() = withContext(Dispatchers.IO) { Closings.read(context) }

    override fun license(file: String): String = context.assets.open("licenses/$file.txt").use { it.readBytes().decodeToString() }

    override fun copy(text: String) =
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(text, text))

    override suspend fun fetch(url: String, token: String): String = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            // A redirection could take the token somewhere else.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (connection.responseCode != 200) throw FetchException(connection.responseCode)
            connection.inputStream.use { it.readBytes().decodeToString() }
        } catch (e: IOException) {
            throw FetchException(null, e)
        } finally {
            connection.disconnect()
        }
    }
}
