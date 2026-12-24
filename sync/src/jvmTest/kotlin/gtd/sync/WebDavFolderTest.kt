// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.ConnectException
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.cert.CertificateException
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How it behaves with servers that answer badly. The real ones are in [RealServerTest]. */
class WebDavFolderTest {
    private val requests = ArrayList<String>()
    private var answer: (HttpExchange) -> Unit = { it.reply(404) }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            exchange.use {
                requests += "${it.requestMethod} ${it.requestURI} ${it.requestHeaders.getFirst("Authorization")}"
                it.requestBody.readBytes()
                answer(it)
            }
        }
        start()
    }
    private val address = "http://127.0.0.1:${server.address.port}"
    private val account = Account("$address/dav/", "ana", "clave", "Mis cosas/gtd")
    private val folder = WebDavFolder(account, requireHttps = false)

    @AfterTest
    fun stop() = server.stop(0)

    private fun HttpExchange.reply(code: Int, body: String = "", vararg headers: Pair<String, String>) {
        headers.forEach { (name, value) -> responseHeaders.add(name, value) }
        val bytes = body.toByteArray()
        sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    private fun problemOf(work: () -> Unit) = assertFailsWith<SyncException> { work() }.problem

    @Test
    fun `each answer of the server is explained`() {
        val expected = mapOf(
            401 to Problem.AccessDenied, 403 to Problem.AccessDenied, 423 to Problem.ServerBusy,
            503 to Problem.ServerBusy, 507 to Problem.NoSpace, 500 to Problem.ServerError(500),
            200 to Problem.NotWebDav, 405 to Problem.NotWebDav,
        )
        for ((code, problem) in expected) {
            answer = { it.reply(code) }
            assertEquals(problem, problemOf { folder.list("a") }, "$code")
        }
        server.stop(0)
        assertEquals(Problem.Offline, problemOf { folder.list("a") })
    }

    @Test
    fun `the password does not follow a redirection`() {
        answer = { it.reply(301, "", "Location" to "$address/other/") }
        assertEquals(Problem.NotWebDav, problemOf { folder.list("a") })
        assertEquals(1, requests.size)
    }

    @Test
    fun `without https nothing is sent`() {
        assertEquals(Problem.NotSecure, problemOf { WebDavFolder(account) })
        assertEquals(Problem.NotSecure, problemOf { NextcloudLogin.start(address, "x") })
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `a certificate that nobody vouches for is refused before sending the password`() {
        val folder = createTempDirectory().toFile()
        val store = File(folder, "server.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        ProcessBuilder(
            keytool, "-genkeypair", "-keystore", store.path, "-storepass", "prueba", "-storetype", "PKCS12",
            "-keyalg", "EC", "-dname", "CN=localhost", "-ext", "san=dns:localhost",
        ).start().waitFor()
        val keys = KeyStore.getInstance(store, "prueba".toCharArray())
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, "prueba".toCharArray()) }.keyManagers
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        https.httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply { init(managers, null, null) })
        https.createContext("/") { exchange -> exchange.use { requests += "it arrived" } }
        https.start()
        try {
            val url = "https://localhost:${https.address.port}/"
            assertEquals(Problem.BadCertificate, problemOf { WebDavFolder(account.copy(url = url)).list() })
            assertTrue(requests.isEmpty())
        } finally {
            https.stop(0)
            folder.deleteRecursively()
        }
    }

    @Test
    fun `the certificate is blamed even if another address of the server did not answer`() {
        val client = OkHttpClient.Builder().addInterceptor {
            throw ConnectException("Refused").apply { addSuppressed(SSLHandshakeException("Bad").initCause(CertificateException())) }
        }.build()
        val request = Request.Builder().url(address).build()
        assertEquals(Problem.BadCertificate, problemOf { client.exchange(request) { } })
    }

    @Test
    fun `a listing with whole addresses, spaces and other files is understood`() {
        answer = {
            it.reply(
                207,
                """<?xml version="1.0"?><D:multistatus xmlns:D="DAV:" xmlns:x="urn:x">
                <D:response><D:href>/dav/Mis%20cosas/gtd/a/</D:href><D:propstat><D:prop>
                <D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>
                <D:response><D:href>$address/dav/Mis%20cosas/gtd/a/b%20c.age</D:href><D:propstat><D:prop>
                <x:getcontentlength>9</x:getcontentlength><D:getcontentlength>12</D:getcontentlength>
                <D:getlastmodified>Wed, 23 Dec 2026 20:00:00 GMT</D:getlastmodified><D:resourcetype/>
                </D:prop></D:propstat></D:response>
                <D:response><D:href>/dav/Mis%20cosas/gtd/a/%2e%2e/</D:href></D:response>
                <D:response><D:href>/dav/Mis%20cosas/gtd/a/deep/er</D:href></D:response>
                </D:multistatus>""",
                "Date" to "Wed, 23 Dec 2026 20:00:10 GMT",
            )
        }
        assertEquals(listOf(RemoteFile("b c.age", false, 12, 1_798_056_000_000)), folder.list("a"))
        assertTrue(requests.single().startsWith("PROPFIND /dav/Mis%20cosas/gtd/a/ Basic "))
    }

    @Test
    fun `a listing cannot read files of the phone`() {
        answer = {
            it.reply(
                207,
                """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/hostname">]>
                <D:multistatus xmlns:D="DAV:"><D:response><D:href>/dav/Mis%20cosas/gtd/a/&x;</D:href></D:response></D:multistatus>""",
            )
        }
        assertEquals(Problem.NotWebDav, problemOf { folder.list("a") })
    }

    @Test
    fun `a truncated download is not taken for a file`() {
        answer = {
            it.sendResponseHeaders(200, 1000)
            it.responseBody.write(ByteArray(10))
            it.responseBody.flush()
            it.close()
        }
        assertEquals(Problem.Offline, problemOf { folder.get("a") })
    }

    @Test
    fun `the login does not trust the addresses the server gives`() {
        answer = {
            when {
                it.requestURI.path.endsWith("/login/v2") -> it.reply(
                    200, """{"poll":{"token":"t","endpoint":"http://evil.example/nc/login/v2/poll"},"login":"http://evil.example/nc/login/v2/flow/z"}""",
                )
                it.requestURI.path.endsWith("/poll") ->
                    if (requests.size < 3) it.reply(404)
                    else it.reply(200, """{"server":"http://evil.example","loginName":"ana@example.org","appPassword":"p"}""")
                else -> it.reply(
                    207,
                    """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/nc/remote.php/dav/</d:href><d:propstat><d:prop>
                    <d:current-user-principal><d:href>/nc/remote.php/dav/principals/users/ana%20m/</d:href></d:current-user-principal>
                    </d:prop></d:propstat></d:response></d:multistatus>""",
                )
            }
        }
        val login = NextcloudLogin.start("$address/nc/index.php/apps/files/?dir=/", "Teléfono 手机", requireHttps = false)
        assertEquals("$address/nc/login/v2/flow/z", login.browserUrl)
        assertNull(login.finish("gtd"))
        assertEquals(Account("$address/nc/remote.php/dav/files/ana%20m/", "ana@example.org", "p", "gtd"), login.finish("gtd"))
    }

    @Test
    fun `a connection goes on after closing the app at any point`() {
        var isAccepted = false
        var isBusy = true
        var isGiven = false
        answer = {
            when {
                it.requestURI.path.endsWith("/login/v2") -> it.reply(200, """{"poll":{"token":"t","endpoint":"$address/login/v2/poll"},"login":"$address/login/v2/flow/z"}""")
                // As the real one, it says it only once.
                it.requestURI.path.endsWith("/poll") -> if (!isAccepted || isGiven) it.reply(404) else {
                    isGiven = true
                    it.reply(200, """{"server":"$address","loginName":"ana","appPassword":"p"}""")
                }
                isBusy -> it.reply(503)
                else -> it.reply(207, """<d:multistatus xmlns:d="DAV:"></d:multistatus>""")
            }
        }
        val secrets = MemorySecrets()
        var time = 1_000_000L
        fun open() = Connection(secrets) { time }

        assertFalse(open().isWaiting)
        open().begin(NextcloudLogin.start(address, "x", requireHttps = false))
        assertTrue(open().isWaiting)
        assertEquals("$address/login/v2/flow/z", open().browserUrl)
        assertNull(open().ask("Urdimbre"))
        isAccepted = true
        assertEquals(Problem.ServerBusy, problemOf { open().ask("Urdimbre") })
        assertTrue(isGiven)
        isBusy = false
        // What was given is still good, however late one comes back.
        time += 24 * 60 * 60 * 1000L
        val account = open().ask("Urdimbre")
        assertEquals("p", account?.password)
        assertEquals(account, open().account)
        assertFalse(open().isWaiting)
        open().choose("/Mis datos/Urdimbre/")
        assertEquals("Mis datos/Urdimbre", open().account?.folder)
        open().end()
        assertNull(open().account)
    }

    @Test
    fun `a connection that nobody accepts ends`() {
        answer = {
            if (it.requestURI.path.endsWith("/poll")) it.reply(404)
            else it.reply(200, """{"poll":{"token":"t","endpoint":"$address/login/v2/poll"},"login":"$address/login/v2/flow/z"}""")
        }
        val secrets = MemorySecrets()
        var time = 1_000_000L
        val connection = Connection(secrets) { time }
        connection.begin(NextcloudLogin.start(address, "x", requireHttps = false))
        time += 21 * 60 * 1000L
        assertFalse(Connection(secrets) { time }.isWaiting)
        assertNull(connection.ask("Urdimbre"))
        assertFalse(connection.isWaiting)
        assertNull(secrets.secret)
    }

    @Test
    fun `an address is understood however it is written`() {
        for (text in listOf("nube.example.org", " https://nube.example.org/ ", "https://nube.example.org/index.php/login", "https://nube.example.org/apps/dashboard/")) {
            assertEquals("https://nube.example.org/", NextcloudLogin.serverOf(text).toString())
        }
        assertEquals("https://example.org/nube", NextcloudLogin.serverOf("example.org/nube/index.php/apps/files").toString())
        assertEquals("https://example.org:8443/", NextcloudLogin.serverOf("example.org:8443").toString())
        assertEquals(Problem.NotWebDav, problemOf { NextcloudLogin.serverOf("no es una dirección") })
    }

    @Test
    fun `secrets do not show up when something is printed`() {
        val state = SyncState("0001-aaaaaa", "AGE-SECRET-KEY-1", "x")
        assertFalse("clave" in account.toString() || "SECRET" in state.toString())
    }
}
