// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.converter

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Measure
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SecretStore
import gtd.sync.Sync
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class ConverterTest {
    private val folder = Files.createTempDirectory("gtd-converter").toFile()
    private val day = LocalDate(2026, 3, 9)
    private var time = 1_800_000_000_000

    /** What a phone with version 0.3.24 left. */
    private val phone = File(folder, "phone.db").let {
        File("../data/src/jvmTest/resources/version-0.3.24.db").copyTo(it)
        Database(BundledSQLiteDriver(), it.path) { time++ }
    }

    @AfterTest
    fun clean() {
        phone.close()
        folder.deleteRecursively()
    }

    private fun amount(usual: Double?, unit: String, order: Double = 0.0) =
        Measure("Amount", order = order, retired = usual == null, isNumber = true, unit = unit, usual = usual, addsUp = true)

    private fun check(db: Database) {
        val now = db.snapshot
        fun measures(id: String) = now.actions.getValue(id).measures
        fun noted(id: String) = now.records.of(id).map { it.measures }
        assertEquals(mapOf(KEY to amount(20.0, "pages")), measures("read"))
        assertEquals(mapOf("e" to Measure("Energy", order = 1.0), KEY to amount(5.5, "km")), measures("run"))
        assertEquals(mapOf(KEY to amount(null, "")), measures("before"))
        assertEquals(emptyMap(), measures("never"))
        assertEquals(listOf(mapOf(KEY to 20.0), mapOf(KEY to 12.5)), noted("read"))
        // The one that had been taken back does not come back.
        assertEquals(listOf(mapOf("e" to 4.0, KEY to 5.5)), noted("run"))
        assertEquals(listOf(mapOf(KEY to 3.0)), noted("before"))
        assertEquals("Late" to LocalDate(2026, 3, 10), now.records.of("read").last().run { note to occasion })
        assertEquals("r1-amount", now.days.getValue("$day").mark)
        assertTrue("trash" !in now.actions)
        assertTrue(conversionOf(db, "Amount").isEmpty)
    }

    @Test
    fun `everything is where it was, but in what is noted`() {
        val before = phone.snapshot.records.of("read").map { Triple(it.day, it.sequence, it.occasion) }
        val conversion = conversionOf(phone, "Amount")
        assertEquals(listOf("It had one", "Read: 20 pages", "Run: 5.5 km"), conversion.names)
        assertEquals(4, conversion.marks)
        convert(phone, conversion)
        check(phone)
        assertEquals(before, phone.snapshot.records.of("read").map { Triple(it.day, it.sequence, it.occasion) })
    }

    @Test
    fun `it reaches the devices through the server, also from two computers at once`() {
        val server = Server()
        val account = Account("https://example.org", "ana", "x", Sync.OWN_FOLDER)
        var secret: String? = null
        val sync = Sync(phone, object : SecretStore {
            override fun load() = secret
            override fun save(new: String?) { secret = new }
        }, open = { server })
        assertNull(sync.create(account, "clave").problem)
        Visit { server }.use { one ->
            Visit { server }.use { other ->
                val both = listOf(one, other)
                for (visit in both) assertNull(visit.sync.join(account, "clave").problem)
                for (visit in both) convert(visit.db, conversionOf(visit.db, "Amount"))
                for (visit in both) assertNull(visit.sync.sync().problem)
            }
        }
        assertNull(sync.sync().problem)
        check(phone)
        // The next one finds nothing to do.
        Visit { server }.use {
            assertNull(it.sync.join(account, "clave").problem)
            check(it.db)
        }
    }

    private class Server : RemoteFolder {
        private val files = LinkedHashMap<String, ByteArray>()
        private val folders = hashSetOf("")
        override val serverTime = null
        override fun list(path: String): List<RemoteFile>? {
            if (path !in folders) return null
            val start = if (path.isEmpty()) "" else "$path/"
            fun isInside(name: String) = name.startsWith(start) && name != path && '/' !in name.removePrefix(start)
            return folders.filter { it.isNotEmpty() && isInside(it) }.map { RemoteFile(it.removePrefix(start), true, 0, null) } +
                files.filterKeys(::isInside).map { (name, bytes) -> RemoteFile(name.removePrefix(start), false, bytes.size.toLong(), null) }
        }
        override fun get(path: String) = files[path]
        override fun create(path: String, bytes: ByteArray) = files.putIfAbsent(path, bytes) == null
        override fun delete(path: String) {
            files.keys.removeAll { it == path || it.startsWith("$path/") }
            folders.removeAll { it == path || it.startsWith("$path/") }
        }
        override fun makeFolder(path: String) { folders += path }
        override fun deleteIfEmpty() = Unit
    }
}
