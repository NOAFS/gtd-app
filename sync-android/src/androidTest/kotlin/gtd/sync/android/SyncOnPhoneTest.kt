// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync.android

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gtd.core.log.Body
import gtd.core.log.Change
import gtd.core.log.ChangeLog
import gtd.sync.Account
import gtd.sync.AgeCrypto
import gtd.sync.Passwords
import gtd.sync.Problem
import gtd.sync.Sync
import gtd.sync.SyncException
import gtd.sync.UnreadableSecrets
import gtd.sync.WebDavFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** What can only be known on Android: its own XML, its cryptography, its memory and the Keystore. */
@RunWith(AndroidJUnit4::class)
class SyncOnPhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun secretsAreKeptEncryptedAndSurviveTheirFileBeingBroken() {
        val file = File(context.noBackupFilesDir, "test.secret")
        val secrets = KeystoreSecrets(context, "test")
        secrets.save(null)
        assertNull(secrets.load())
        secrets.save("clave ñ")
        secrets.save("clave ñ 2")
        assertEquals("clave ñ 2", KeystoreSecrets(context, "test").load())
        assertFalse("clave" in file.readBytes().toString(Charsets.UTF_8))

        for (broken in listOf(ByteArray(0), ByteArray(5), file.readBytes().also { it[20]++ })) {
            file.writeBytes(broken)
            assertFailsWith<UnreadableSecrets> { KeystoreSecrets(context, "test").load() }
        }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        KeystoreSecrets(context, "test").save("sin llave")
        keys.deleteEntry("test")
        repeat(2) { assertFailsWith<UnreadableSecrets> { KeystoreSecrets(context, "test").load() } }
        assertFalse(keys.containsAlias("test"), "Reading does not put another key in its place")
        KeystoreSecrets(context, "test").save("otra")
        assertEquals("otra", KeystoreSecrets(context, "test").load())
        secrets.save(null)
        assertNull(KeystoreSecrets(context, "test").load())
    }

    @Test
    fun theRealCostOfThePasswordFitsInThePhone() {
        val crypto = AgeCrypto()
        val key = crypto.newKey()
        val password = Passwords.suggest()
        val (locked, time) = measureTimedValue { crypto.lockKey(key, password) }
        Log.i("gtd-sync", "Locking the key took $time")
        assertEquals(key, crypto.unlockKey(locked, password))
        assertNull(crypto.unlockKey(locked, "$password x"))
        val lines = List(20_000) { "línea $it" }
        assertEquals(lines, crypto.open(key, crypto.seal(key, lines.asSequence())).toList())
    }

    @Test
    fun theXmlOfTheServerCannotReadFilesOfThePhone() {
        val body = """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///proc/self/cmdline">]>
            <D:multistatus xmlns:D="DAV:"><D:response><D:href>/a/&x;</D:href></D:response></D:multistatus>"""
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread {
                try {
                    server.accept().use {
                        it.getInputStream().read(ByteArray(8192))
                        it.getOutputStream().write(
                            "HTTP/1.1 207 Multi-Status\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                                .toByteArray(),
                        )
                    }
                } catch (_: IOException) {
                    // The app may hang up as soon as it sees what it is.
                }
            }
            val folder = WebDavFolder(Account("http://127.0.0.1:${server.localPort}/", "a", "b", "a"), requireHttps = false)
            assertEquals(Problem.NotWebDav, assertFailsWith<SyncException> { folder.list() }.problem)
        }
    }

    /** With -e webdav http://10.0.2.2:port/, a WebDAV server on the computer. */
    @Test
    fun aReinstalledPhoneRecoversEverything() {
        val url = InstrumentationRegistry.getArguments().getString("webdav")
        assumeNotNull(url)
        val account = Account(url!!, "anonymous", "none", "gtd ñ ${System.nanoTime()}")
        fun phone(log: ChangeLog, name: String) =
            Sync(log, KeystoreSecrets(context, name).also { it.save(null) }, open = { WebDavFolder(it, requireHttps = false) })

        val oldLog = MemoryLog("a")
        val old = phone(oldLog, "test-old")
        val password = Passwords.suggest()
        repeat(100) { oldLog.write("antes $it") }
        assertEquals(false, old.hasData(account).getOrThrow())
        assertNull(old.create(account, password).problem)
        oldLog.write("después")
        assertNull(old.sync().problem)

        val newLog = MemoryLog("b")
        val new = phone(newLog, "test-new")
        assertEquals(true, new.hasData(account).getOrThrow())
        assertEquals(Problem.WrongPassword, new.join(account, "no es esta clave").problem)
        assertNull(new.join(account, password).problem)
        assertEquals(oldLog.all, newLog.all)
        assertTrue(new.status.lastSuccess != null)
        old.disconnect()
        new.disconnect()
    }

    private class MemoryLog(override val device: String) : ChangeLog {
        val all = sortedMapOf<String, MutableList<Change>>()

        fun write(text: String) {
            val own = all.getOrPut(device) { ArrayList() }
            own += Change(device, own.size + 1L, own.size + 1L, Body.Set("action", text, "name", JsonPrimitive(text)))
        }

        override fun heads() = all.mapValues { it.value.size.toLong() }
        override fun changes(device: String, afterSeq: Long, limit: Int) =
            all[device].orEmpty().drop(afterSeq.toInt()).take(limit)

        override fun receive(changes: List<Change>) = changes.forEach {
            val known = all.getOrPut(it.device) { ArrayList() }
            if (it.seq == known.size + 1L) known += it else check(it.seq <= known.size)
        }

        override fun renewDevice(keep: Long) = error("Nobody repeats a device here")
    }
}
