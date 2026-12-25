// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A server that wants to exhaust the phone. These tests have the memory that Android gives an app. */
class HeavyServerTest {
    private val threads = Executors.newCachedThreadPool()
    private var pieces = 0
    private var piece = ByteArray(0)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = threads
        createContext("/") { exchange ->
            runCatching {
                exchange.use {
                    it.requestBody.readBytes()
                    it.sendResponseHeaders(207, 0)
                    it.responseBody.write("""<d:multistatus xmlns:d="DAV:">""".toByteArray())
                    repeat(pieces) { _ -> it.responseBody.write(piece) }
                    it.responseBody.write("</d:multistatus>".toByteArray())
                }
            }
        }
        start()
    }
    private val folder = WebDavFolder(Account("http://127.0.0.1:${server.address.port}/dav/", "ana", "clave", "gtd"), requireHttps = false)

    @AfterTest
    fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    @Test
    fun `an endless list does not fill the memory`() {
        piece = "<d:response/>".repeat(80_000).toByteArray()
        pieces = 60
        assertEquals(Problem.ServerAltersFiles, assertFailsWith<SyncException> { folder.list() }.problem)
    }

    @Test
    fun `the longest list that is read fits in the memory`() {
        piece = "<d:response/>".repeat(80_000).toByteArray()
        pieces = 15
        assertEquals(emptyList(), folder.list())
    }

    @Test
    fun `an answer that never ends is given up`() {
        assertTrue(httpClient.callTimeoutMillis in 1..20 * 60 * 1000)
    }
}
