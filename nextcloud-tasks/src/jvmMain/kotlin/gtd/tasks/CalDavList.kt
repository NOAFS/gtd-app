// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.Edition
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import gtd.sync.WebDavXml
import gtd.sync.bytes
import gtd.sync.exchange
import gtd.sync.expect
import gtd.sync.httpClient
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** The app's own list of tasks in a server. The names are those of the files in it. */
interface TaskList {
    class File(val name: String, val etag: String?, val text: String)

    /** Changes when anything in the list does. Null if the list does not exist. */
    fun tag(): String?

    fun create(title: String)
    fun all(): List<File>

    /** Writes over the version [etag], or something new if it is null. False if there is another one there. */
    fun put(name: String, text: String, etag: String?): Boolean

    /** False if it is no longer the version [etag]. */
    fun delete(name: String, etag: String): Boolean

    /** Removes the whole list from the server, without leaving it in the trash. */
    fun deleteAll()
}

/** Another place of the Nextcloud where [account] is, with the user that its addresses have. Null if it is not a Nextcloud. */
internal fun nextcloudUrl(account: Account, path: (user: String) -> List<String>): HttpUrl? {
    val files = account.url.toHttpUrlOrNull() ?: return null
    val now = files.pathSegments.filter { it.isNotEmpty() }
    val at = now.size - 4
    // …/remote.php/dav/files/<user>
    if (at < 0 || now.subList(at, at + 3) != listOf("remote.php", "dav", "files")) return null
    val builder = files.newBuilder().encodedPath("/").query(null).fragment(null)
    (now.take(at) + path(now.last())).forEach { builder.addPathSegment(it) }
    return builder.build()
}

class CalDavList(account: Account, private val requireHttps: Boolean = true) : TaskList {
    private val url: HttpUrl = (urlOf(account) ?: throw SyncException(Problem.NotWebDav))
        .also { if (requireHttps && !it.isHttps) throw SyncException(Problem.NotSecure) }
    private val credentials = Credentials.basic(account.user, account.password, Charsets.UTF_8)

    override fun tag(): String? {
        val found = send("PROPFIND", url, TAG, "Depth" to "0") { response ->
            if (response.code == 404) return@send null
            response.expect(207)
            WebDavXml.parse(response.bytes()).firstOrNull() ?: throw SyncException(Problem.NotWebDav)
        } ?: return null
        if (!found.isTrashed) return found.calendarTag ?: throw SyncException(Problem.NotWebDav)
        // In the trash a list still answers, but nobody sees it and its name is taken.
        deleteAll()
        return null
    }

    override fun create(title: String) {
        val name = title.replace("&", "&amp;").replace("<", "&lt;")
        val body = """<?xml version="1.0" encoding="utf-8"?><c:mkcalendar xmlns:d="DAV:" xmlns:c="$CALDAV"><d:set><d:prop>
            |<d:displayname>$name</d:displayname><c:supported-calendar-component-set><c:comp name="VTODO"/>
            |</c:supported-calendar-component-set></d:prop></d:set></c:mkcalendar>
        """.trimMargin()
        send("MKCALENDAR", url, body.toRequestBody(XML)) { it.expect(201) }
    }

    override fun all(): List<TaskList.File> = send("REPORT", url, TASKS, "Depth" to "1") { response ->
        response.expect(207)
        WebDavXml.parse(response.bytes()).mapNotNull { entry ->
            val name = url.resolve(entry.href)?.pathSegments?.lastOrNull { it.isNotEmpty() }
            val data = entry.calendarData
            if (name == null || data == null) null else TaskList.File(name, entry.etag?.takeIf(::canBeSent), data)
        }
    }

    /** One with other characters could not go back in a header, and the attempt would close the app. */
    private fun canBeSent(etag: String) = etag.all { it in ' '..'~' }

    override fun put(name: String, text: String, etag: String?): Boolean {
        val condition = if (etag == null) "If-None-Match" to "*" else "If-Match" to etag
        return send("PUT", urlOf(name), text.toRequestBody(CALENDAR), condition) { response ->
            if (response.code == 412) return@send false
            response.expect(200, 201, 204)
            true
        }
    }

    override fun delete(name: String, etag: String): Boolean = send("DELETE", urlOf(name), null, "If-Match" to etag) { response ->
        if (response.code == 412) return@send false
        response.expect(200, 204, 404)
        true
    }

    override fun deleteAll() = send("DELETE", url, null, "X-NC-CalDAV-No-Trashbin" to "1") { it.expect(200, 204, 404) }

    private fun urlOf(name: String) = url.newBuilder().setPathSegment(url.pathSize - 1, name).build()

    private fun <T> send(
        method: String,
        url: HttpUrl,
        body: RequestBody? = null,
        vararg headers: Pair<String, String>,
        use: (Response) -> T,
    ): T {
        val request = Request.Builder().url(url).method(method, body).header("Authorization", credentials)
        headers.forEach { (name, value) -> request.header(name, value) }
        return httpClient.exchange(request.build(), use)
    }

    companion object {
        /** Always the same, so that the list is found again after installing the app anew. */
        private val NAME get() = Edition.taskList

        private const val CALDAV = "urn:ietf:params:xml:ns:caldav"
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val CALENDAR = "text/calendar; charset=utf-8".toMediaType()
        private val TAG = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:s="http://calendarserver.org/ns/"
            | xmlns:n="http://nextcloud.com/ns"><d:prop><s:getctag/><n:deleted-at/></d:prop></d:propfind>
        """.trimMargin().toRequestBody(XML)
        private val TASKS = """<?xml version="1.0" encoding="utf-8"?><c:calendar-query xmlns:d="DAV:" xmlns:c="$CALDAV">
            |<d:prop><d:getetag/><c:calendar-data/></d:prop>
            |<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VTODO"/></c:comp-filter></c:filter></c:calendar-query>
        """.trimMargin().toRequestBody(XML)

        /** Whether the server of [account] is a Nextcloud, which is where the lists are. */
        fun isPossible(account: Account): Boolean = urlOf(account) != null

        private fun urlOf(account: Account): HttpUrl? = nextcloudUrl(account) { user -> listOf("remote.php", "dav", "calendars", user, NAME, "") }
    }
}
