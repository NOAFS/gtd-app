// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Capture
import gtd.data.Database
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** The password of the folder in resources that version 0.3.14 wrote. Also in tools/sync-app-test.py. */
private const val PASSWORD = "old key from before"

/** What whoever comes from version 0.3.14 does with their data: strengthen the key and lose nothing. */
class OldFolderTest {
    private val files = kotlin.io.path.createTempDirectory().toFile()
    private val server = File(files, "server").also { File(javaClass.getResource("/folder-0.3.14")!!.toURI()).copyRecursively(it) }
    private val open = ArrayList<Database>()

    @AfterTest
    fun clean() {
        open.forEach { it.close() }
        files.deleteRecursively()
    }

    private inner class Device {
        private val secrets = object : SecretStore {
            var secret: String? = null
            override fun load() = secret
            override fun save(secret: String?) {
                this.secret = secret
            }
        }
        val db = Database(BundledSQLiteDriver(), File(files, "${open.size}.db").path) { System.currentTimeMillis() }.also { open += it }
        val sync = Sync(db, secrets, open = { DiskFolder(server) })
        val notes get() = db.snapshot.captures.values.map { it.text }.toSet()

        fun join() = assertNull(sync.join(Account("https://nube.example.org", "ana", "x", "f"), PASSWORD).problem)
        fun note(text: String) = db.write { put(Capture(Database.newId(), text, LocalDate(2026, 12, 26))) }
    }

    @Test
    fun `strengthening the key of a real folder loses nothing`() {
        val phone = Device().apply { join() }
        assertEquals(setOf("Plums", "Cherries", "Figs"), phone.notes)
        assertFalse(phone.sync.status.isKeyPostQuantum)
        phone.note("Pears")

        assertNull(phone.sync.renewKey(PASSWORD).problem)
        assertTrue(phone.sync.status.isKeyPostQuantum)
        for (file in server.walk().filter { it.isFile }) {
            val kind = file.readBytes().toString(Charsets.ISO_8859_1).lineSequence().elementAt(1)
            assertTrue(if (file.name == "key.age") "scrypt" in kind else "mlkem768x25519" in kind, "${file.name}: $kind")
        }

        phone.note("Grapes")
        assertNull(phone.sync.sync().problem)
        val reinstalled = Device().apply { join() }
        assertEquals(setOf("Plums", "Cherries", "Figs", "Pears", "Grapes"), reinstalled.notes)
        assertTrue(reinstalled.sync.status.isKeyPostQuantum)
    }
}

/** A folder of this computer, as a server would keep it. */
private class DiskFolder(private val root: File) : RemoteFolder {
    override val serverTime get() = System.currentTimeMillis()
    override fun list(path: String): List<RemoteFile>? =
        File(root, path).listFiles()?.map { RemoteFile(it.name, it.isDirectory, it.length(), it.lastModified()) }
    override fun get(path: String) = File(root, path).takeIf { it.isFile }?.readBytes()
    override fun create(path: String, bytes: ByteArray) = File(root, path).let { if (it.exists()) false else { it.writeBytes(bytes); true } }
    override fun replace(path: String, bytes: ByteArray) = File(root, path).writeBytes(bytes)
    override fun delete(path: String) { File(root, path).deleteRecursively() }
    override fun makeFolder(path: String) { File(root, path).mkdirs() }
    override fun deleteIfEmpty() { root.delete() }
}
