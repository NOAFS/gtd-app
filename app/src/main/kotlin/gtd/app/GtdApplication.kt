// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.res.Configuration
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.glance.appwidget.updateAll
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.data.Copies
import gtd.sync.Sync
import gtd.sync.android.Background
import gtd.sync.android.KeystoreSecrets
import gtd.sync.android.SyncHost
import gtd.tasks.SharedTasks
import gtd.ui.AppStore
import gtd.ui.Language
import gtd.ui.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture

class GtdApplication : Application(), SyncHost {
    /** What there is to show: null while the data are being read. */
    var opened by mutableStateOf<Result<Opened>?>(null)
        private set

    class Opened(
        val store: AppStore, val sync: Sync, val tasks: NextcloudTasks, val platform: Platform,
        val reminders: AndroidReminders, val recoveredFrom: LocalDate?,
    )

    var hasToldAboutRecovery = false

    private val opening = CompletableFuture<Opened>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // SQLite comes with the app: the system's one deletes a database that it finds damaged.
    private val copies by lazy { Copies(BundledSQLiteDriver(), File(filesDir, "data"), System::currentTimeMillis) }

    override fun onCreate() {
        super.onCreate()
        readLanguage(resources.configuration)
        // Reading years of records takes a moment, so the screen does not wait for it.
        scope.launch {
            val result = runCatching(::open)
            result.fold(opening::complete, opening::completeExceptionally)
            opened = result
            result.onFailure { Log.e("gtd", "The data cannot be opened", it) }
        }
    }

    private fun open(): Opened {
        val files = copies.open(installation())
        val db = files.db
        val sync = Sync(db, KeystoreSecrets(this))
        var last = db.heads()[db.device]
        db.listen {
            updateWidget()
            // What comes from other phones does not have to go back.
            val own = db.heads()[db.device]
            if (own != last && sync.status.isOn) Background.changed(this)
            last = own
        }
        if (sync.status.isOn) Background.start(this)
        val store = AppStore(db) { LocalDateTime.now().toKotlinLocalDateTime() }
        val tasks = NextcloudTasks(SharedTasks(db, { sync.account }))
        val reminders = AndroidReminders(this, store)
        store.onRemindersChanged = { scope.launch { reminders.update() } }
        // An alarm is lost if the system stops the app by force.
        reminders.deliver()
        return Opened(store, sync, tasks, AndroidPlatform(this, ServerSync(this, sync, tasks), tasks, reminders), reminders, files.recoveredFrom)
    }

    /** Waits for the data. Not for the main thread. */
    fun await(): Opened = opening.get()

    override val sync: Sync get() = await().sync

    override fun afterSync() = await().tasks.update()

    /** The person opens the app or comes back to it. */
    fun comeBack() {
        scope.launch {
            val now = runCatching(::await).getOrNull() ?: return@launch
            now.store.refreshDay()
            if (now.sync.status.isOn) Background.opened(this@GtdApplication)
        }
    }

    fun leave() {
        val store = opened?.getOrNull()?.store ?: return
        scope.launch { runCatching { copies.makeDaily(store.db, store.today) }.onFailure { Log.e("gtd", "The daily copy failed", it) } }
    }

    private var widgetUpdate: Job? = null

    /** Several changes in a row update it once. */
    @Synchronized
    fun updateWidget() {
        widgetUpdate?.cancel()
        widgetUpdate = scope.launch {
            delay(300)
            opened?.getOrNull()?.store?.refreshDay()
            TodayWidget().updateAll(this@GtdApplication)
            opened?.getOrNull()?.reminders?.update()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        readLanguage(newConfig)
    }

    /** Who has the phone in another language of Spain also reads Spanish better than English. */
    private fun readLanguage(configuration: Configuration) {
        Language.isSpanish = configuration.locales[0].language in setOf("es", "ca", "gl", "eu", "ast", "an", "oc")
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
