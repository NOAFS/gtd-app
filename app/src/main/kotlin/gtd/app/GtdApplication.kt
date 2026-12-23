// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.annotation.SuppressLint
import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.data.Copies
import gtd.ui.AppStore
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

class GtdApplication : Application() {
    /** What there is to show: null while the data are being read. */
    var opened by mutableStateOf<Result<Opened>?>(null)
        private set

    class Opened(val store: AppStore, val recoveredFrom: LocalDate?)

    var hasToldAboutRecovery = false

    private val opening = CompletableFuture<Opened>()

    // SQLite comes with the app: the system's one deletes a database that it finds damaged.
    private val copies by lazy { Copies(BundledSQLiteDriver(), File(filesDir, "data"), System::currentTimeMillis) }

    override fun onCreate() {
        super.onCreate()
        // Reading years of records takes a moment, so the screen does not wait for it.
        thread(name = "open") {
            val result = runCatching {
                val files = copies.open(installation())
                Opened(AppStore(files.db) { LocalDateTime.now().toKotlinLocalDateTime() }, files.recoveredFrom)
            }
            result.fold(opening::complete, opening::completeExceptionally)
            opened = result
        }
    }

    /** Waits for the data. Not for the main thread. */
    fun await(): Opened = opening.get()

    /** Called when the person leaves the app. */
    fun makeDailyCopy() {
        val store = opened?.getOrNull()?.store ?: return
        thread(name = "copy") { runCatching { copies.makeDaily(store.db, store.today) } }
    }

    /** Different on each phone and after installing again, even if the files are copied over. */
    @SuppressLint("HardwareIds")
    private fun installation(): String {
        val file = File(noBackupFilesDir, "installation")
        if (!file.exists()) file.writeText(UUID.randomUUID().toString())
        val phone = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        val digest = MessageDigest.getInstance("SHA-256").digest("${file.readText()} $phone".encodeToByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
