// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import com.sun.net.httpserver.HttpServer
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The worst that a broken or malicious server does is that the list is not updated. */
class HostileServerTest {
    private var code = 207
    private var answer = ""
    private var headers = emptyMap<String, String>()
    private val asked = ArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            asked += "${exchange.requestMethod} ${exchange.requestURI}"
            headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            val bytes = answer.encodeToByteArray()
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        start()
    }
    private val root = "http://127.0.0.1:${server.address.port}"
    private val account = Account("$root/remote.php/dav/files/ana/", "ana", "secret", "GTD")
    private val list = CalDavList(account, requireHttps = false)

    @AfterTest fun close() = server.stop(0)

    private fun entry(href: String, etag: String, data: String) =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:getetag>$etag</d:getetag><c:calendar-data>$data</c:calendar-data></d:prop></d:propstat></d:response>"""

    private fun multi(content: String) = """<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">$content</d:multistatus>"""

    @Test
    fun `names and versions never lead out of the list`() {
        answer = multi(
            entry("/remote.php/dav/files/ana/GTD/../../x%2F..%2Fy.ics", "&quot;1&quot;", "x") + entry("https://elsewhere.example/b.ics", "ñ&#10;Evil: 1", "x"),
        )
        val files = list.all()
        assertNull(files.last().etag, "It cannot go in a header")
        asked.clear()
        code = 204
        answer = ""
        for (file in files) {
            list.put(file.name, "x", file.etag)
            file.etag?.let { list.delete(file.name, it) }
        }
        val folder = "/remote.php/dav/calendars/ana/urdimbre-tasks/"
        for (one in asked) {
            val path = one.substringAfter(' ')
            assertEquals(folder, path.substring(0, path.lastIndexOf('/') + 1), one)
        }
    }

    @Test
    fun `nothing from outside is read and the password follows nobody`() {
        answer = """<!DOCTYPE d [<!ENTITY a "aaaa"><!ENTITY b SYSTEM "file:///etc/hostname">]>""" + multi(entry("/a.ics", "1", "&a;&b;"))
        assertEquals(Problem.NotWebDav, assertFailsWith<SyncException> { list.all() }.problem)
        code = 302
        answer = ""
        headers = mapOf("Location" to "$root/elsewhere")
        asked.clear()
        assertFailsWith<SyncException> { list.all() }
        assertEquals(1, asked.size)
        assertEquals(Problem.NotSecure, assertFailsWith<SyncException> { CalDavList(account) }.problem)
    }
}
