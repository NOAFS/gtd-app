// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import java.io.File

/** The data on the disk of the computer, which [EncryptedDriver] reads and writes. */
object EncryptedFiles {
    const val NAME = "urdimbre.db"

    /** Whether [key] opens some of the data in [folder], although a part may be damaged. */
    fun opens(folder: File, key: ByteArray): Boolean {
        return (listOf(File(folder, NAME)) + copies(folder)).any { it.exists() && runCatching { hasTables(it, key) }.getOrDefault(false) }
    }

    /** Those that the program makes by itself next to the data. */
    internal fun copies(folder: File): List<File> = File(folder, "copies").listFiles().orEmpty().filter { it.name.endsWith(".db") }

    private fun hasTables(file: File, key: ByteArray) =
        EncryptedDriver(key).open(file.path).use { db -> db.prepare("SELECT 1 FROM sqlite_master WHERE type = 'table'").use { it.step() } }
}
