// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A copy made without asking for the password, in a zip that needs nothing of the app to be opened:
 * the [key], encrypted with the password, and the [data], encrypted with that key. See docs/sync.md.
 */
internal class CopyFile(val key: ByteArray, val data: ByteArray) {
    fun pack(): ByteArray {
        val out = ByteArrayOutputStream(key.size + data.size + 512)
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in listOf(KEY_FILE to key, DATA_FILE to data)) {
                // Encrypted bytes cannot be made smaller.
                val entry = ZipEntry(name)
                entry.method = ZipEntry.STORED
                entry.size = bytes.size.toLong()
                entry.crc = CRC32().apply { update(bytes) }.value
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    companion object {
        private const val DATA_FILE = "copy.age"

        /** Null if [bytes] are not one of these. */
        fun unpack(bytes: ByteArray): CopyFile? {
            if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return null
            val parts = HashMap<String, ByteArray>()
            try {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    for (entry in generateSequence { zip.nextEntry }) {
                        if (entry.name != KEY_FILE && entry.name != DATA_FILE) continue
                        // Made by somebody else, it could take all the memory once open.
                        if (entry.method != ZipEntry.STORED) throw SyncException(Problem.Damaged(1))
                        parts[entry.name] = zip.readBytes()
                    }
                }
            } catch (e: IOException) {
                throw SyncException(Problem.Damaged(1), e)
            }
            return CopyFile(parts[KEY_FILE] ?: throw SyncException(Problem.Damaged(1)), parts[DATA_FILE] ?: throw SyncException(Problem.Damaged(1)))
        }
    }
}
