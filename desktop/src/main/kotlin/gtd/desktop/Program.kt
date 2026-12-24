// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.data.Copies
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.RemoteFolder
import gtd.sync.Sync
import gtd.sync.WebDavFolder
import gtd.ui.AppStore
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.LocalDateTime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime

/** Lets only one program use the data at a time. It has to be kept until [end], or the turn is lost. */
class Turn(home: Home) {
    private val channel = FileChannel.open(home.file("lock").toPath(), CREATE, WRITE)
    private val lock: FileLock? = channel.tryLock()
    val isMine get() = lock != null
    fun end() = channel.close()
}

/** Everything that is open while the window is. */
class Program(home: Home, secrets: gtd.sync.SecretStore = DesktopSecrets(home), open: (Account) -> RemoteFolder = { WebDavFolder(it) }) {
    private val copies = Copies(BundledSQLiteDriver(), home.data, System::currentTimeMillis)
    private val opened = copies.open(home.installation())
    private val db: Database = opened.db

    /** The day of the copy in use, if the file was damaged. */
    val recoveredFrom: LocalDate? = opened.recoveredFrom
    val store = AppStore(db) { LocalDateTime.now().toKotlinLocalDateTime() }
    val sync = Sync(db, secrets, open = open)
    val background = Background(sync, { db.heads()[db.device] }, always = ::makeCopy)

    init {
        db.listen { background.changed() }
        background.start()
    }

    private fun makeCopy() {
        runCatching { copies.makeDaily(db, store.today) }.onFailure { println("The daily copy failed: $it") }
    }

    fun close() {
        makeCopy()
        background.finish(limit = 8_000)
        db.close()
    }
}
