// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import java.io.File

/**
 * Opens the database in [folder] and keeps a few copies next to it, in case the file gets damaged: the
 * last seven daily ones, one that is at least a week older and one that is at least a month older. Nothing is ever deleted because it cannot be read: it is set aside.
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
        for ((day, copy) in (all(WEEKLY) + all(MONTHLY) + all()).entries.sortedByDescending { it.key }) {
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

    /** The copies by their day. The names of the daily ones only have that. */
    private fun all(prefix: String = ""): Map<LocalDate, File> = copies.listFiles().orEmpty().filter { it.name.startsWith(prefix) }.mapNotNull { file ->
        runCatching { LocalDate.parse(file.name.removePrefix(prefix).removeSuffix(".db")) to file }.getOrNull()
    }.toMap()

    /**
     * Takes out of the daily copies what is no longer going to be in the database. The weekly and
     * the monthly one keep it until another one takes their place: going back to them is going back to that day.
     */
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
            dropOld(today)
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
        all().entries.sortedByDescending { it.key }.drop(KEPT).reversed().forEach { retire(it.key, it.value) }
    }

    /** A daily copy that is no longer needed is the next weekly one if it is time, and the weekly one the next monthly one. */
    private fun retire(day: LocalDate, copy: File) {
        val (lastWeek, weekly) = latest(WEEKLY) ?: (null to null)
        if (lastWeek != null && lastWeek.plus(1, DateTimeUnit.WEEK) > day) {
            copy.delete()
            return
        }
        rename(copy, WEEKLY, day)
        if (lastWeek == null || weekly == null) return
        val (lastMonth, monthly) = latest(MONTHLY) ?: (null to null)
        if (lastMonth != null && lastMonth.plus(1, DateTimeUnit.MONTH) > lastWeek) {
            weekly.delete()
            return
        }
        rename(weekly, MONTHLY, lastWeek)
        monthly?.delete()
    }

    private fun rename(copy: File, prefix: String, day: LocalDate) = check(copy.renameTo(File(copies, "$prefix$day.db"))) { "The copy could not be named" }

    private fun latest(prefix: String): Pair<LocalDate, File>? = all(prefix).entries.maxByOrNull { it.key }?.toPair()

    /**
     * What was erased cannot stay for ever in the weekly and the monthly copy, even if nothing changes any more and
     * so nothing takes their place. The daily ones have everything there is.
     */
    @Synchronized
    private fun dropOld(today: LocalDate) {
        if (all().isEmpty()) return
        for (prefix in listOf(WEEKLY, MONTHLY)) {
            val latest = latest(prefix)?.first
            for ((day, copy) in all(prefix)) if (day != latest || day.plus(LONGEST, DateTimeUnit.DAY) <= today) copy.delete()
        }
    }

    companion object {
        private const val INSTALLATION = "installation"
        private const val LAST_COPY = "lastCopy"
        private const val LAST_TIDY = "lastTidy"
        private const val KEPT = 7
        private const val WEEKLY = "week-"
        private const val MONTHLY = "month-"

        /** In days. */
        private const val LONGEST = 60

        /** Whether [e] says that the file is damaged, and not that something else has failed, such as the space. */
        fun isDamage(e: Exception): Boolean {
            val message = e.message.orEmpty()
            return Regex("""code:? (11|26)\b""").containsMatchIn(message) || "malformed" in message || "not a database" in message
        }
    }
}
