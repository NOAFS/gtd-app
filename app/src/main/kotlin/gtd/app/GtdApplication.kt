// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.glance.appwidget.updateAll
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Edition
import gtd.core.effectiveDay
import gtd.core.forGame
import gtd.data.Copies
import gtd.sync.Connection
import gtd.sync.CopyPlace
import gtd.sync.CopyPlan
import gtd.sync.PeriodicCopies
import gtd.sync.Sync
import gtd.sync.android.Background
import gtd.sync.android.KeystoreSecrets
import gtd.sync.android.SyncHost
import gtd.tasks.SharedDays
import gtd.tasks.SharedTasks
import gtd.ui.AppStore
import gtd.ui.CopiesControl
import gtd.ui.Language
import gtd.ui.Platform
import gtd.ui.WidgetHeld
import gtd.ui.completeInWidget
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
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class GtdApplication : Application(), SyncHost {
    /** What there is to show: null while the data are being read. */
    var opened by mutableStateOf<Result<Opened>?>(null)
        private set

    class Opened(
        val store: AppStore, val sync: Sync, val tasks: NextcloudTasks, val days: ServerDays, val copies: CopiesControl, val game: GameLink, val platform: Platform,
        val reminders: AndroidReminders, val recoveredFrom: LocalDate?,
    )

    var hasToldAboutRecovery = false

    val language = AppLanguage(this, ::updateWidget)
    val zoom by lazy { AppZoom(this) }

    val lock by lazy { AndroidLock(this) }

    val widgets by lazy { Widgets(this, ::updateWidget) }

    private val opening = CompletableFuture<Opened>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // SQLite comes with the app: the system's one deletes a database that it finds damaged.
    private val copies by lazy { Copies(BundledSQLiteDriver(), File(filesDir, "data"), System::currentTimeMillis) }

    override fun onCreate() {
        super.onCreate()
        Edition.set(isTrial = packageName.endsWith(".debug"))
        Closings.watch(this)
        language.read(resources.configuration)
        isDark = isDark(resources.configuration)
        // With the colours of the wallpaper, they have to follow it. Some systems do not have any.
        runCatching {
            WallpaperManager.getInstance(this).addOnColorsChangedListener({ _, _ -> updateWidget() }, Handler(Looper.getMainLooper()))
        }
        // The first screen reads them while the data are being opened in another thread, and what Compose finds
        // half made by another thread closes the app. So they are made here, before there is another.
        zoom
        lock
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
        val days = ServerDays(SharedDays(db, { sync.account }))
        val outside = CopiesControl(
            sync.periodicCopies(
                object : PeriodicCopies.Memory {
                    override var text
                        get() = db.local("copies")
                        set(value) = db.setLocal("copies", value)
                },
            ) { PhoneFolder(this, it.id.toUri()) },
            Dispatchers.IO, onChange = ::keepCopies,
        )
        outside.view.plan?.let(::keepCopies)
        val reminders = AndroidReminders(this, store)
        store.onRemindersChanged = { scope.launch { reminders.update() } }
        store.onAccentChanged = ::updateWidget
        val game = GameLink(
            this, KeystoreSecrets(this, "game"), scope,
            read = { tags -> db.snapshot.run { forGame(effectiveDay(LocalDateTime.now().toKotlinLocalDateTime(), settings.changeHour), tags, store::nameOf) } },
            memory = object : GameLink.Memory {
                override var text
                    get() = db.local("game.days")
                    set(value) = db.setLocal("game.days", value)
                override var tags
                    get() = db.local("game.tags").orEmpty().lines().filter { it.isNotEmpty() }.toSet()
                    set(value) = db.setLocal("game.tags", value.joinToString("\n").ifEmpty { null })
            },
        )
        // An alarm is lost if the system stops the app by force.
        reminders.deliver()
        return Opened(store, sync, tasks, days, outside, game, AndroidPlatform(this, ServerSync(this, sync, tasks, days, Connection(KeystoreSecrets(this, "connecting"))), tasks, days, outside, game, reminders, language, zoom, widgets, lock), reminders, files.recoveredFrom)
    }

    /** Waits for the data. Not for the main thread. */
    fun await(): Opened = opening.get()

    /** As [await], but null if it takes more than [seconds] or cannot be done. */
    fun await(seconds: Long): Opened? = try {
        opening.get(seconds, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        null
    } catch (_: ExecutionException) {
        null
    }

    override val sync: Sync get() = await().sync

    override fun afterSync() = await().run {
        tasks.update()
        days.update()
        copies.update()
    }

    override fun makeCopy() = await().copies.update()

    private fun keepCopies(plan: CopyPlan?) {
        if (plan == null) Background.stopCopies(this) else Background.keepCopies(this, isOnServer = plan.place is CopyPlace.Server)
        PhoneFolder.keepOnly(this, (plan?.place as? CopyPlace.Device)?.id)
    }

    /** The person opens the app or comes back to it. */
    fun comeBack() {
        scope.launch {
            val now = runCatching(::await).getOrNull() ?: return@launch
            now.store.refreshDay()
            widgets.refresh()
            if (now.sync.status.isOn) Background.opened(this@GtdApplication)
        }
    }

    fun leave() {
        val now = opened?.getOrNull() ?: return
        scope.launch {
            runCatching { copies.tidy(now.store.db, now.store.today) }.onFailure { Log.e("gtd", "The daily copy failed", it) }
            now.copies.update()
        }
    }

    private var widgetUpdate: Job? = null

    /** Several changes in a row update it once. */
    @Synchronized
    fun updateWidget() {
        widgetUpdate?.cancel()
        widgetUpdate = scope.launch {
            delay(300)
            opened?.getOrNull()?.store?.refreshDay()
            widgets.refresh()
            TodayWidget().updateAll(this@GtdApplication)
            opened?.getOrNull()?.reminders?.update()
            opened?.getOrNull()?.game?.note()
        }
    }

    /** Completes a line of the widget and leaves it marked in its place for a moment. */
    fun completeInWidget(actionId: String, measures: Map<String, Double>? = null, note: String = "") {
        val line = await().store.completeInWidget(actionId, widgets.held, measures, note) ?: return
        widgets.hold(line)
        releaseLater(line)
    }

    /** Lets a [line] that was completed in the widget go, after the moment that the person has to take it back. */
    private fun releaseLater(line: WidgetHeld) {
        scope.launch {
            delay(TIME_TO_TAKE_BACK)
            widgets.release(line)
        }
        // The system can stop the app before that, and the line would stay on the home screen. Android
        // may be late with it, but it only counts then.
        val intent = PendingIntent.getBroadcast(
            this, 0, Intent(this, TodayWidgetReceiver::class.java).setAction(TodayWidgetReceiver.RELEASE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, System.currentTimeMillis() + 2 * TIME_TO_TAKE_BACK, intent)
    }

    private var isDark = false

    private fun isDark(now: Configuration) = now.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val wasSpanish = Language.isSpanish
        val wasDark = isDark
        language.follow(newConfig)
        isDark = isDark(newConfig)
        // The shadow of the letters does not change by itself with the phone.
        if (Language.isSpanish != wasSpanish || isDark != wasDark) updateWidget()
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

    private companion object {
        const val TIME_TO_TAKE_BACK = 3_500L
    }
}
