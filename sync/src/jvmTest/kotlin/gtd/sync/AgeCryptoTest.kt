// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import at.favre.lib.hkdf.HKDF
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgeCryptoTest {
    /** The first and the third example of RFC 5869, which has no salt. */
    @Test fun theKeysAreDerivedAsTheStandardSays() {
        fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val key = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        val wanted = bytes("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865")
        val hkdf = HKDF.fromHmacSha256()
        assertContentEquals(wanted, hkdf.extractAndExpand(salt, key, info, 42))
        assertContentEquals(wanted, hkdf.expand(hkdf.extract(salt, key), info, 42))
        val withoutSalt = bytes("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8")
        assertContentEquals(withoutSalt, hkdf.extractAndExpand(null, key, null, 42))
        assertContentEquals(withoutSalt, hkdf.expand(hkdf.extract(ByteArray(0), key), ByteArray(0), 42))
    }

    private val crypto = AgeCrypto(workFactor = 2)

    @Test
    fun `what is sealed comes out the same`() {
        val key = crypto.newKey()
        // Around the 64 KB in which age cuts files, and with text that does not compress.
        for (size in listOf(0, 1, 100, 65_535, 65_536, 65_537, 300_000)) {
            val lines = listOf("ñandú €", crypto.sha256(byteArrayOf(1)).repeat(size / 64 + 1).take(size), "fin")
            assertEquals(lines, crypto.open(key, crypto.seal(key, lines.asSequence())).toList())
        }
    }

    @Test
    fun `the keys from before go on working and new ones are post-quantum`() {
        val old = kage.crypto.x25519.X25519Identity.new().encodeToString()
        assertEquals(listOf("uno"), crypto.open(old, crypto.seal(old, sequenceOf("uno"))).toList())
        assertEquals(old, crypto.unlockKey(crypto.lockKey(old, "x"), "x"))
        val new = crypto.newKey()
        assertTrue("mlkem768x25519" in crypto.seal(new, sequenceOf("uno")).toString(Charsets.ISO_8859_1).lineSequence().elementAt(1))
        assertFailsWith<DamagedFileException> { crypto.open(old, crypto.seal(new, sequenceOf("uno"))).toList() }
    }

    @Test
    fun `any altered or cut file is rejected before giving anything`() {
        val key = crypto.newKey()
        val sealed = crypto.seal(key, sequenceOf("uno", "dos"))
        for (i in sealed.indices) {
            val altered = sealed.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertFailsWith<DamagedFileException>("byte $i") { crypto.open(key, altered).toList() }
            assertFailsWith<DamagedFileException>("cut at $i") { crypto.open(key, sealed.copyOf(i)).toList() }
        }
        assertFailsWith<DamagedFileException> { crypto.open(key, sealed + 0).toList() }
        assertFailsWith<DamagedFileException> { crypto.open(crypto.newKey(), sealed).toList() }
    }

    @Test
    fun `the key opens only with its password`() {
        val key = crypto.newKey()
        val locked = crypto.lockKey(key, "contraseña con eñe")
        assertEquals(key, crypto.unlockKey(locked, "contraseña con eñe"))
        assertEquals(key, crypto.unlockKey(locked, "  contrasen\u0303a con en\u0303e\n"), "typed on another keyboard")
        assertNull(crypto.unlockKey(locked, "contraseña con ene"))
        for (i in locked.indices) {
            val altered = locked.copyOf().also { it[i] = (it[i] + 1).toByte() }
            val result = runCatching { crypto.unlockKey(altered, "contraseña con eñe") }
            assertTrue(result.getOrNull() == null && (result.isSuccess || result.exceptionOrNull() is DamagedFileException))
        }
    }

    @Test
    fun `a password for a server that asks for too much memory is refused`() {
        val locked = AgeCrypto(workFactor = 2).lockKey(crypto.newKey(), "x").toString(Charsets.ISO_8859_1)
        val greedy = locked.replaceFirst(Regex(" 2\n"), " 30\n").toByteArray(Charsets.ISO_8859_1)
        assertFailsWith<DamagedFileException> { crypto.unlockKey(greedy, "x") }
    }

    @Test
    fun `the same content is never encrypted twice in the same way`() {
        val key = crypto.newKey()
        assertNotEquals(crypto.sha256(crypto.seal(key, sequenceOf("a"))), crypto.sha256(crypto.seal(key, sequenceOf("a"))))
    }

    /** The promise of being able to leave: the data opens with the age command and nothing else. */
    @Test
    fun `the age command opens the files`() {
        if (runCatching { ProcessBuilder("age", "--version").start().waitFor() }.getOrNull() != 0) return
        val folder = kotlin.io.path.createTempDirectory().toFile()
        try {
            val key = crypto.newKey()
            val file = File(folder, "f.age").apply { writeBytes(crypto.seal(key, sequenceOf("hola", "adiós"))) }
            val keyFile = File(folder, "key.txt").apply { writeText("$key\n") }
            val process = ProcessBuilder("age", "-d", "-i", keyFile.path, file.path).start()
            assertEquals("hola\nadiós\n", GZIPInputStream(process.inputStream).reader().readText())
        } finally {
            folder.deleteRecursively()
        }
    }

    /** What docs/days.md says, and what a program of the person does. */
    @Test
    fun `the age command opens what is encrypted for another key`() {
        if (runCatching { ProcessBuilder("age", "--version").start().waitFor() }.getOrNull() != 0) return
        val folder = kotlin.io.path.createTempDirectory().toFile()
        try {
            val key = crypto.newKey()
            val file = File(folder, "f.json.age").apply { writeBytes(crypto.sealFor(crypto.publicHalf(key), "{ñ}".toByteArray())) }
            val keyFile = File(folder, "key.txt").apply { writeText("$key\n") }
            assertEquals("{ñ}", ProcessBuilder("age", "-d", "-i", keyFile.path, file.path).start().inputStream.reader().readText())
            assertFalse(key in crypto.publicHalf(key))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `suggested passwords are good and different`() {
        val some = List(200) { Passwords.suggest(if (it % 2 == 0) "es" else "en") }
        assertEquals(200, some.toSet().size)
        assertTrue(some.all { it.split(" ").size == 6 && Passwords.isAcceptable(it) })
        for (bad in listOf("", "corta", "aaaaaaaaaaaaaaaa", "            a")) assertFalse(Passwords.isAcceptable(bad))
    }
}
