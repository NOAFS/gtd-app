// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.datetime.LocalDate
import java.io.File

/**
 * Opens the database in [folder] and keeps a few daily copies next to it, in case the file gets
 * damaged. Nothing is ever deleted because it cannot be read: it is set aside.
 */
class Copies(private val driver: SQLiteDriver, private val folder: File, name: String, private val clock: () -> Long) {
    constructor(driver: SQLiteDriver, folder: File, clock: () -> Long) : this(driver, folder, "gtd.db", clock)

    private val file = File(folder, name)
    private val copies = File(folder, "copies")

    class Opened(val db: Database, /** The day of the copy in use, if the database was damaged. */ val recoveredFrom: LocalDate?)

    /**
     * [installation] identifies this app on this phone. If the files come from another phone, this
     * one takes a new name, because two phones with the same name would mix up their changes.
     */
    fun open(installation: String): Opened {
        folder.mkdirs()
        val opened = try {
            Opened(Database(driver, file.path, clock), null)
        } catch (e: Exception) {
            if (!isDamage(e)) throw e
            recover()
        }
        val db = opened.db
        val before = db.local(INSTALLATION)
        if (opened.recoveredFrom != null || (before != null && before != installation)) {
            // Other phones may already have later changes of this one, so their numbers cannot be used again.
            db.renewDevice(db.heads()[db.device] ?: 0)
        }
        if (before != installation) db.setLocal(INSTALLATION, installation)
        db.erasing = ::erase
        return opened
    }

    private fun recover(): Opened {
        val aside = File(folder, "damaged-${clock()}").apply { mkdirs() }
        for (suffix in listOf("", "-wal", "-shm")) File(file.path + suffix).let { if (it.exists()) it.renameTo(File(aside, it.name)) }
        for ((day, copy) in all().entries.sortedByDescending { it.key }) {
            copy.copyTo(file, overwrite = true)
            try {
                return Opened(Database(driver, file.path, clock), day)
            } catch (e: Exception) {
                if (!isDamage(e)) throw e
                for (suffix in listOf("", "-wal", "-shm")) File(file.path + suffix).delete()
            }
        }
        // Without copies, the only way to go on is to start empty. Synchronising brings the rest back.
        return Opened(Database(driver, file.path, clock), LocalDate(1970, 1, 1))
    }

    private fun all(): Map<LocalDate, File> = copies.listFiles().orEmpty().mapNotNull { file ->
        runCatching { LocalDate.parse(file.name.removeSuffix(".db")) to file }.getOrNull()
    }.toMap()

    /** Takes out of the copies what is no longer going to be in the database. */
    @Synchronized
    private fun erase(changes: Set<Database.ChangeId>, inTheDatabase: () -> Unit) {
        for (copy in all().values) {
            try {
                driver.open(copy.path).use { db ->
                    db.execSQL("PRAGMA secure_delete = ON")
                    db.execSQL("BEGIN IMMEDIATE")
                    with(Database) { db.eraseChanges(changes) }
                    db.execSQL("COMMIT")
                }
            } catch (e: Exception) {
                // It would be of no use to go back to it.
                if (isDamage(e)) copy.delete() else throw e
            }
        }
        inTheDatabase()
    }

    /** Once a day, erases what was deleted long ago and makes a copy. */
    fun tidy(db: Database, today: LocalDate) {
        if (db.local(LAST_TIDY) != today.toString()) {
            // First the copy, in case something went wrong with what comes next.
            makeDaily(db, today)
            db.eraseOld(DAYS_IN_TRASH)
            db.setLocal(LAST_TIDY, today.toString())
        }
        makeDaily(db, today)
    }

    /** Makes the copy of [today] if there is not one yet and something has changed. */
    @Synchronized
    fun makeDaily(db: Database, today: LocalDate) {
        val heads = db.heads().entries.sortedBy { it.key }.joinToString { "${it.key}:${it.value}" }
        val target = File(copies, "$today.db")
        if (target.exists() || heads.isEmpty() || db.local(LAST_COPY) == heads) return
        copies.mkdirs()
        val unfinished = File(copies, "unfinished")
        unfinished.delete()
        db.copyTo(unfinished.path)
        check(unfinished.renameTo(target)) { "The copy could not be named" }
        db.setLocal(LAST_COPY, heads)
        all().entries.sortedByDescending { it.key }.drop(KEPT).forEach { it.value.delete() }
    }

    companion object {
        private const val INSTALLATION = "installation"
        private const val LAST_COPY = "lastCopy"
        private const val LAST_TIDY = "lastTidy"
        private const val KEPT = 7

        /** Whether [e] says that the file is damaged, and not that something else has failed, such as the space. */
        fun isDamage(e: Exception): Boolean {
            val message = e.message.orEmpty()
            return Regex("""code:? (11|26)\b""").containsMatchIn(message) || "malformed" in message || "not a database" in message
        }
    }
}
