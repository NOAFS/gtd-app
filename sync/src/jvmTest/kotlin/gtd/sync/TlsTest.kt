// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import okhttp3.Request
import org.conscrypt.Conscrypt

/** What is agreed with servers of each kind, with real connections inside this computer. */
class TlsTest {
    private val folder = kotlin.io.path.createTempDirectory().toFile()
    private val threads = Executors.newCachedThreadPool()
    private val servers = ArrayList<SSLServerSocket>()
    private val password = "changeit".toCharArray()
    /** An authority and, signed by it, the certificate of the server, as nearly every server has. */
    private val made = File(folder, "made.p12").let { file ->
        fun make(alias: String, vararg more: String) {
            val done = ProcessBuilder(
                "${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", alias, "-keyalg", "EC",
                "-storetype", "PKCS12", "-keystore", file.path, "-storepass", String(password), *more,
            ).redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor()
            check(done == 0) { "keytool failed" }
        }
        make("authority", "-dname", "CN=Authority", "-ext", "bc:c")
        make("a", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost", "-signer", "authority")
        make("other", "-dname", "CN=Another authority", "-ext", "bc:c")
        KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
    }

    /** Only what the server has. */
    private val keys = KeyStore.getInstance("PKCS12").apply {
        load(null, null)
        setKeyEntry("a", made.getKey("a", password), password, made.getCertificateChain("a"))
    }

    private fun trusting(alias: String): X509TrustManager = KeyStore.getInstance("PKCS12").let { store ->
        store.load(null, null)
        store.setCertificateEntry("a", made.getCertificate(alias))
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private val trusted = trusting("authority")

    /** What has reached a server after agreeing on the key. */
    private var requests = 0

    @AfterTest
    fun stop() {
        PostQuantum.isRequired = false
        PostQuantum.isConnected = null
        servers.forEach { it.close() }
        threads.shutdownNow()
        folder.deleteRecursively()
    }

    private fun server(groups: List<String>, version: String = "TLSv1.3"): String {
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }.keyManagers
        val context = SSLContext.getInstance("TLS", Conscrypt.newProvider()).apply { init(managers, null, null) }
        val server = context.serverSocketFactory.createServerSocket(0, 10, InetAddress.getByName("localhost")) as SSLServerSocket
        server.enabledProtocols = arrayOf(version)
        servers += server
        threads.execute {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() as SSLSocket }.getOrNull() ?: break
                runCatching {
                    socket.use {
                        Conscrypt.setNamedGroups(it, groups.toTypedArray())
                        val lines = it.inputStream.bufferedReader()
                        while (lines.readLine().isNotEmpty()) Unit
                        requests++
                        it.outputStream.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                        it.outputStream.flush()
                    }
                }
            }
        }
        return "https://localhost:${server.localPort}/"
    }

    private fun ask(url: String, isStrict: Boolean): String {
        PostQuantum.isRequired = isStrict
        return client(trusted, isStrict).exchange(Request.Builder().url(url).build()) { it.bytes().decodeToString() }
    }

    private fun problem(url: String, isStrict: Boolean) = assertFailsWith<SyncException> { ask(url, isStrict) }.problem

    @Test
    fun `it is post-quantum whenever the server can`() {
        val both = server(listOf("X25519MLKEM768", "X25519"))
        for (isStrict in listOf(false, true)) {
            PostQuantum.isConnected = null
            assertEquals("ok", ask(both, isStrict))
            assertEquals(true, PostQuantum.isConnected)
        }
    }

    @Test
    fun `a server from before still works if it is not required`() {
        assertEquals("ok", ask(server(listOf("X25519")), isStrict = false))
        assertEquals(false, PostQuantum.isConnected)
        assertEquals("ok", ask(server(listOf("P-256"), "TLSv1.2"), isStrict = false))
        assertEquals(false, PostQuantum.isConnected)
    }

    @Test
    fun `when it is required nothing is sent to a server from before and the reason is said`() {
        assertEquals(Problem.NotPostQuantum, problem(server(listOf("X25519")), isStrict = true))
        assertEquals(Problem.NotPostQuantum, problem(server(listOf("P-256"), "TLSv1.2"), isStrict = true))
        assertEquals(0, requests)
    }

    @Test
    fun `a certificate that is not trusted is still refused`() {
        val url = server(listOf("X25519MLKEM768", "X25519"))
        for (isStrict in listOf(false, true)) {
            PostQuantum.isRequired = isStrict
            val e = assertFailsWith<SyncException> { httpClient.exchange(Request.Builder().url(url).build()) { it.code } }
            assertEquals(Problem.BadCertificate, e.problem)
            // Another authority, and not the one that signed it.
            assertEquals(Problem.BadCertificate, assertFailsWith<SyncException> {
                client(trusting("other"), isStrict).exchange(Request.Builder().url(url).build()) { it.code }
            }.problem)
            // The name in the certificate is that of another server.
            assertEquals(Problem.BadCertificate, problem(url.replace("localhost", "127.0.0.1"), isStrict))
        }
        assertEquals(0, requests)
    }

    @Test
    fun `a server that is not there is not taken for one that cannot`() {
        val url = server(listOf("X25519"))
        servers.single().close()
        assertEquals(Problem.Offline, problem(url, isStrict = true))
    }

    @Test
    fun `requiring it does not use what was open before`() {
        PostQuantum.isRequired = false
        val usual = httpClient
        PostQuantum.isRequired = true
        assertTrue(httpClient !== usual)
    }
}
