// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.data.Copies
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.RemoteFolder
import gtd.sync.Connection
import gtd.sync.PeriodicCopies
import gtd.sync.SecretStore
import gtd.sync.Sync
import gtd.sync.WebDavFolder
import gtd.tasks.ServerCalendars
import gtd.tasks.SharedTasks
import gtd.ui.AppStore
import gtd.ui.CopiesControl
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime

/** Lets only one program use the data at a time. It has to be kept until [end], or the turn is lost. */
class Turn(home: Home) {
    private val channel = FileChannel.open(home.file("lock").toPath(), CREATE, WRITE)
    private val lock: FileLock? = channel.tryLock()
    val isMine get() = lock != null
    fun end() = channel.close()

    companion object {
        /**
         * The turn, or null if another window is open and has taken care of [request]. A window that
         * is closing may still be sending its last changes: it does not answer, and is waited for.
         */
        fun take(home: Home, request: String, patience: Long = 30_000): Turn? {
            val first = Turn(home)
            if (first.isMine) return first
            first.end()
            home.write(SHOW, request.encodeToByteArray())
            val end = System.nanoTime() + patience * 1_000_000
            while (System.nanoTime() < end) {
                Thread.sleep(100)
                val turn = Turn(home)
                if (turn.isMine) return turn
                turn.end()
                if (!home.file(SHOW).exists()) return null
            }
            return null
        }

        /** What another window is asked to do, in a file that it deletes when it has seen it. */
        const val SHOW = "show"
    }
}

/** Everything that is open while the window is. */
class Program(
    home: Home,
    secrets: SecretStore? = null,
    /** What opens the data. Without it, they have to be of those that open by themselves. */
    val key: ByteArray = DataKey(home).openOrCreate() ?: error("It asks for a password"),
    notices: Notices = systemNotices(),
    open: (Account) -> RemoteFolder = { WebDavFolder(it) },
) {
    private val copies = Copies(EncryptedDriver(key), home.data, EncryptedFiles.NAME, System::currentTimeMillis)
    private val opened = copies.open(home.installation())
    private val kept: SecretStore = secrets ?: DesktopSecrets(home, DerivedKey(key))
    private val db: Database = opened.db

    /** The day of the copy in use, if the file was damaged. */
    val recoveredFrom: LocalDate? = opened.recoveredFrom
    val store = AppStore(db) { LocalDateTime.now().toKotlinLocalDateTime() }
    val sync = Sync(db, kept, open = open)
    val connection = Connection((kept as? DesktopSecrets)?.connecting ?: NotKept)
    val tasks = NextcloudTasks(SharedTasks(db, { sync.account }))
    val calendars = ServerCalendars({ sync.account })
    val background = Background(sync, { db.heads()[db.device] }, always = ::makeCopies, afterwards = tasks::update)

    /** The copies that go out of the program. */
    val outside = CopiesControl(
        sync.periodicCopies(
            object : PeriodicCopies.Memory {
                override var text
                    get() = db.local("copies")
                    set(value) = db.setLocal("copies", value)
            },
        ) { ComputerFolder(File(it.id)) },
        Dispatchers.IO,
    )
    val reminders = DesktopReminders(store, notices, bring = { background.bring(BRING_LIMIT) })

    init {
        store.remindAndShowAppointmentsByDefault()
        store.onRemindersChanged = reminders::update
        db.listen {
            background.changed()
            reminders.update()
        }
        background.start()
        reminders.update()
    }

    private fun makeCopy() {
        runCatching { copies.tidy(db, store.today) }.onFailure { println("The daily copy failed: $it") }
    }

    private fun makeCopies() {
        makeCopy()
        outside.update()
    }

    fun close() {
        reminders.close()
        makeCopy()
        background.finish(limit = 8_000)
        db.close()
        (kept as? DesktopSecrets)?.close()
    }

    /** Closes it to encrypt the data again: see [Renewal]. Gives the new key, or null if everything is as it was. */
    fun renewKey(renewal: Renewal, password: String?): ByteArray? {
        close()
        return try {
            check(background.hasEnded(60_000)) { "It is still synchronising" }
            renewal.renew(key, password)
        } catch (e: Exception) {
            println("The key could not be changed: ${e.stackTraceToString()}")
            // The new key is only in the file by now, and the program starts again from it.
            if (renewal.isHalfway) throw e
            null
        }
    }

    private companion object {
        /** A reminder is not held back longer than this to know whether another device has done it. */
        const val BRING_LIMIT = 5_000L
    }
}

/** Only while the program is open. */
private object NotKept : SecretStore {
    override fun load(): String? = null
    override fun save(secret: String?) = Unit
}
