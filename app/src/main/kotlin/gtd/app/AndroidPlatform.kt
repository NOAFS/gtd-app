// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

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
import gtd.ui.FetchException
import gtd.ui.Platform
import gtd.ui.Ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AndroidPlatform(private val context: Context) : Platform {
    override val version: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    override val canSync = false

    @Composable override fun syncStatus(): String? = null

    @Composable override fun SyncScreen(ui: Ui) = Unit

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
            if (uri != null && write != null) scope.launch {
                onSaved(
                    withContext(Dispatchers.IO) {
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
