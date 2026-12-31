// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import java.io.File
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import org.sqlite.mc.SQLiteMCChacha20Config

/**
 * SQLite with every page of the file, and of its log, encrypted and authenticated with [key]: 32 random
 * bytes, for ChaCha20-Poly1305.
 */
class EncryptedDriver(private val key: ByteArray) : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection {
        val config = SQLiteMCChacha20Config.getDefault().withRawUnsaltedKey(key).build()
        // As an address, because after a question mark it would read options.
        return Open(config.createConnection("jdbc:sqlite:" + File(fileName).absoluteFile.toURI()))
    }

    /** Encrypts [file] again with [new]. Nobody else can have it open. */
    fun changeKey(file: File, new: ByteArray) {
        open(file.path).use { db ->
            // With its log beside it, the key cannot be changed.
            db.run("PRAGMA journal_mode = DELETE")
            db.run("PRAGMA rekey = 'raw:${new.joinToString("") { "%02x".format(it) }}'")
        }
        check(EncryptedDriver(new).isWhole(file)) { "The file is not right with its new key" }
    }

    /** Whether every part of [file] can be read. */
    fun isWhole(file: File) = runCatching {
        open(file.path).use { db -> db.prepare("PRAGMA integrity_check").use { it.step() && it.getText(0) == "ok" } }
    }.getOrDefault(false)

    /** Leaves everything in [file], and nothing in its log. */
    fun gather(file: File) {
        open(file.path).use { it.run("PRAGMA wal_checkpoint(TRUNCATE)") }
        check(File("${file.path}-wal").length() == 0L) { "Something has the data open" }
    }

    private fun SQLiteConnection.run(sql: String) = prepare(sql).use { it.step() }

    private class Open(private val connection: Connection) : SQLiteConnection {
        override fun prepare(sql: String): SQLiteStatement = Statement(connection.prepareStatement(sql))
        override fun close() = connection.close()
    }

    /** Columns are counted from 0 here, and from 1 there. */
    private class Statement(private val statement: PreparedStatement) : SQLiteStatement {
        private var rows: ResultSet? = null
        private var hasRun = false
        private val row get() = checkNotNull(rows) { "There is no row" }

        override fun step(): Boolean {
            if (!hasRun) {
                hasRun = true
                rows = if (statement.execute()) statement.resultSet else null
            }
            return rows?.next() ?: false
        }

        override fun reset() {
            rows?.close()
            rows = null
            hasRun = false
        }

        override fun bindBlob(index: Int, value: ByteArray) = statement.setBytes(index, value)
        override fun bindDouble(index: Int, value: Double) = statement.setDouble(index, value)
        override fun bindLong(index: Int, value: Long) = statement.setLong(index, value)
        override fun bindText(index: Int, value: String) = statement.setString(index, value)
        override fun bindNull(index: Int) = statement.setNull(index, java.sql.Types.NULL)
        override fun clearBindings() = statement.clearParameters()

        override fun getBlob(index: Int): ByteArray = row.getBytes(index + 1)
        override fun getDouble(index: Int) = row.getDouble(index + 1)
        override fun getLong(index: Int) = row.getLong(index + 1)
        override fun getText(index: Int): String = row.getString(index + 1)
        override fun isNull(index: Int) = row.getObject(index + 1) == null
        override fun getColumnCount(): Int = statement.metaData.columnCount
        override fun getColumnName(index: Int): String = statement.metaData.getColumnName(index + 1)

        override fun getColumnType(index: Int) = when (row.getObject(index + 1)) {
            null -> SQLITE_DATA_NULL
            is Int, is Long -> SQLITE_DATA_INTEGER
            is Double -> SQLITE_DATA_FLOAT
            is String -> SQLITE_DATA_TEXT
            else -> SQLITE_DATA_BLOB
        }

        override fun close() {
            rows?.close()
            statement.close()
        }
    }
}
