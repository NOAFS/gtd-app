// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.ui.App
import gtd.ui.AppStore
import gtd.ui.AppTheme
import gtd.ui.Storage
import gtd.ui.sampleData
import kotlinx.datetime.toKotlinLocalDateTime
import java.io.File
import java.time.LocalDateTime

class GtdApplication : Application() {
    val store by lazy {
        AppStore(PhoneStorage(File(filesDir, "data.json")), { LocalDateTime.now().toKotlinLocalDateTime() }, ::sampleData)
    }
}

/** [AtomicFile] keeps the previous copy if the phone goes off while writing. */
private class PhoneStorage(file: File) : Storage {
    private val file = AtomicFile(file)

    override fun read() = if (file.baseFile.exists()) file.readFully().decodeToString() else null

    override fun write(text: String) {
        val out = file.startWrite()
        try {
            out.write(text.encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}

class MainActivity : ComponentActivity() {
    private val store get() = (application as GtdApplication).store
    private var capturing by mutableStateOf(false)
    private var cameFromOutside = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent) else capturing = savedInstanceState.getBoolean(CAPTURING)
        setContent {
            AppTheme {
                App(store, capturing, { capturing = it }, onCaptureClosed = ::leaveIfFromOutside)
                BackHandler(capturing) {
                    capturing = false
                    leaveIfFromOutside()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        store.refreshDay()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(CAPTURING, capturing)
    }

    private fun handle(intent: Intent) {
        val shared = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)
        if (shared != null) {
            // What was being written stays, and the shared text goes below it.
            store.keepDraft(listOf(store.data.draft, shared).filter { it.isNotBlank() }.joinToString("\n"))
        }
        if (shared != null || intent.action == CAPTURE) {
            cameFromOutside = true
            capturing = true
        }
    }

    private fun leaveIfFromOutside() {
        if (cameFromOutside) finish()
        cameFromOutside = false
    }

    private companion object {
        const val CAPTURE = "gtd.app.CAPTURE"
        const val CAPTURING = "capturing"
    }
}
