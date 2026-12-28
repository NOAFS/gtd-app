// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL
import gtd.data.Copies
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * The data on the disk of the computer, encrypted since 0.3.22. What earlier versions left is taken to
 * encrypted files. While `gtd.db` has the data, it is the good one, and being cut off at any point only
 * means starting again. Once the new file is whole and has been compared, one transaction empties
 * `gtd.db`. It stays, saying that it is of a later version, so that an earlier one stops there instead of
 * starting without data.
 */
class EncryptedFiles(private val folder: File, key: ByteArray, private val clock: () -> Long = System::currentTimeMillis) {
    private val old = File(folder, "gtd.db")
    private val new = File(folder, NAME)
    private val unfinished = File(folder, "unfinished.db")
    private val plain = EncryptedDriver(null)
    private val encrypted = EncryptedDriver(key)

    val copies = Copies(encrypted, folder, NAME, clock)

    fun open(installation: String): Copies.Opened {
        // As the earlier version would have opened it, with what had not reached the file yet.
        val recoveredFrom = encrypt { plain -> Copies(plain, folder, clock).open(installation).run { db.close(); recoveredFrom } }
        val opened = copies.open(installation)
        return if (opened.recoveredFrom == null && recoveredFrom != null) Copies.Opened(opened.db, recoveredFrom) else opened
    }

    /**
     * Takes to encrypted files what there is without encryption, if there is something. [openOld] opens and
     * closes the old file as an earlier version would, and its answer is the one of this.
     */
    fun <T : Any> encrypt(openOld: (SQLiteDriver) -> T?): T? {
        folder.mkdirs()
        val answer = if (hasOldData()) encryptOld(openOld) else null
        if (!old.exists()) markOld()
        encryptCopies()
        return answer
    }

    private fun hasOldData(): Boolean {
        if (!old.exists()) return false
        // Damaged, it is still what there is, unless it had already been emptied.
        val version = attempt { plain.open(old.path).use { it.version() } } ?: return !new.exists()
        return version < EMPTIED
    }

    private fun <T : Any> encryptOld(openOld: (SQLiteDriver) -> T?): T? {
        val answer = openOld(plain)
        encrypt(old, unfinished)
        // From an attempt that was cut off, or from a backup that has put the old file back.
        if (new.exists()) {
            val aside = File(folder, "replaced-${clock()}").apply { mkdirs() }
            for (suffix in listOf("", "-wal", "-shm")) File(new.path + suffix).let { if (it.exists()) move(it, File(aside, it.name)) }
        }
        move(unfinished, new)
        markOld()
        return answer
    }

    /** Leaves it without data, and later than what the versions without encryption can read. */
    private fun markOld() = plain.open(old.path).use { db ->
        db.execSQL("PRAGMA journal_mode = WAL")
        db.execSQL("PRAGMA synchronous = FULL")
        // What there was is written over.
        db.execSQL("PRAGMA secure_delete = ON")
        db.execSQL("BEGIN IMMEDIATE")
        for (table in db.tables()) db.execSQL("DROP TABLE \"$table\"")
        db.execSQL("PRAGMA user_version = $EMPTIED")
        db.execSQL("COMMIT")
        db.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
        db.execSQL("VACUUM")
        db.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
    }

    private fun encryptCopies() {
        val files = File(folder, "copies").listFiles().orEmpty()
        for (file in files) {
            if (!file.isFile || file.inputStream().use { it.readNBytes(HEADER.size) }.contentEquals(HEADER).not()) continue
            if (!file.name.endsWith(".db")) {
                file.delete()
                continue
            }
            try {
                encrypt(file, unfinished)
                move(unfinished, file)
            } catch (e: Exception) {
                println("A daily copy could not be encrypted: $e")
                // A damaged one is of no use, and would stay there to be read. Otherwise, the next time may go well.
                if (Copies.isDamage(e)) file.delete()
            }
        }
    }

    /** On Windows, an antivirus that is looking at a file that has just been written does not let it be moved for a moment. */
    private fun move(from: File, to: File) {
        for (wait in listOf(50L, 200L, 800L, 2_000L)) {
            try {
                Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                return
            } catch (e: FileSystemException) {
                println("A file could not be moved yet: $e")
                Thread.sleep(wait)
            }
        }
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    /** Copies everything to an encrypted file, and compares what has been written with what there was. */
    private fun encrypt(from: File, to: File) {
        for (suffix in listOf("", "-journal", "-wal", "-shm")) File(to.path + suffix).delete()
        plain.open(from.path).use { source ->
            encrypted.open(to.path).use { target ->
                target.execSQL("PRAGMA synchronous = FULL")
                target.execSQL("BEGIN IMMEDIATE")
                for (sql in source.texts("SELECT sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY type DESC")) target.execSQL(sql)
                for (table in source.tables()) copy(table, source, target)
                target.execSQL("PRAGMA user_version = ${source.version()}")
                target.execSQL("COMMIT")
            }
            encrypted.open(to.path).use { target ->
                check(target.tables() == source.tables() && target.version() == source.version()) { "The encrypted file is not the same" }
                for (table in source.tables()) compare(table, source, target)
            }
        }
    }

    private fun copy(table: String, source: SQLiteConnection, target: SQLiteConnection) = source.prepare("SELECT * FROM \"$table\"").use { read ->
        val places = List(read.getColumnCount()) { "?" }.joinToString()
        target.prepare("INSERT INTO \"$table\" VALUES ($places)").use { write ->
            while (read.step()) {
                for ((i, value) in read.row().withIndex()) {
                    when (value) {
                        null -> write.bindNull(i + 1)
                        is Long -> write.bindLong(i + 1, value)
                        else -> write.bindText(i + 1, value as String)
                    }
                }
                write.step()
                write.reset()
            }
        }
    }

    private fun compare(table: String, source: SQLiteConnection, target: SQLiteConnection) =
        source.prepare("SELECT * FROM \"$table\"").use { one ->
            target.prepare("SELECT * FROM \"$table\"").use { other ->
                do {
                    val hasMore = one.step()
                    check(hasMore == other.step() && (!hasMore || one.row() == other.row())) { "The encrypted file is not the same" }
                } while (hasMore)
            }
        }

    companion object {
        const val NAME = "urdimbre.db"

        /** What the versions without encryption take for data of a later one. */
        private const val EMPTIED = 2L
        private val HEADER = "SQLite format 3\u0000".encodeToByteArray()

        /** Whether [key] opens some of the data in [folder], although a part may be damaged. */
        fun opens(folder: File, key: ByteArray): Boolean {
            val files = listOf(File(folder, NAME)) + File(folder, "copies").listFiles().orEmpty().filter { it.name.endsWith(".db") }
            return files.any { file ->
                file.exists() && runCatching { EncryptedDriver(key).open(file.path).use { it.tables().isNotEmpty() } }.getOrDefault(false)
            }
        }

        private fun SQLiteConnection.version() = prepare("PRAGMA user_version").use { it.step(); it.getLong(0) }

        private fun SQLiteConnection.texts(sql: String): List<String> = prepare(sql).use { buildList { while (it.step()) add(it.getText(0)) } }

        private fun SQLiteConnection.tables() = texts("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")

        private fun SQLiteStatement.row(): List<Any?> = List(getColumnCount()) {
            when (getColumnType(it)) {
                SQLITE_DATA_NULL -> null
                SQLITE_DATA_INTEGER -> getLong(it)
                SQLITE_DATA_TEXT -> getText(it)
                else -> error("There is no such value in these data")
            }
        }
    }
}
