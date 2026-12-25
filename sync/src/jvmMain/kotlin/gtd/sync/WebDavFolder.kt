// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.IOException
import java.security.cert.CertificateException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.serialization.Serializable
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * How to reach the folder. [url] is the root of the user's files in WebDAV, and [folder] the path
 * inside it where the app keeps its own.
 */
@Serializable
data class Account(val url: String, val user: String, val password: String, val folder: String) {
    // Keeps the password out of logs and error messages.
    override fun toString() = "Account($user, $folder)"

    /** The whole path of the folder in the server. */
    fun path(): List<String> = pathOf(url) + segments(folder)

    /** Whether only the password of the server can be different. */
    fun isSamePlace(other: Account): Boolean {
        val (mine, theirs) = listOf(this, other).map { it.url.toHttpUrlOrNull() ?: return false }
        return mine.host == theirs.host && mine.port == theirs.port && user == other.user && path() == other.path()
    }

    /** The same server and user, in the folder with that whole [path]. */
    fun at(path: List<String>): Account {
        val base = pathOf(url)
        if (path.size > base.size && path.take(base.size) == base) return copy(folder = path.drop(base.size).joinToString("/"))
        val root = url.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/") ?: throw SyncException(Problem.NotWebDav)
        path.dropLast(1).forEach { root.addPathSegment(it) }
        return copy(url = root.addPathSegment("").build().toString(), folder = path.last())
    }

    private fun pathOf(url: String) = url.toHttpUrlOrNull()?.pathSegments.orEmpty().filter { it.isNotEmpty() }
}

/** The names in a path. Throws SyncException if it could lead outside. */
internal fun segments(path: String): List<String> = path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    .onEach { if (it == "." || it == "..") throw SyncException(Problem.NotWebDav) }

/** Also for what other modules ask of the same server. */
val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    // The others begin again with each byte, and a server could hold the phone for ever with them.
    .callTimeout(15, TimeUnit.MINUTES)
    // A redirection could take the password somewhere else.
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

/** A folder in Nextcloud or in any other WebDAV server. */
class WebDavFolder(account: Account, private val requireHttps: Boolean = true) : RemoteFolder {
    private val base: HttpUrl = (account.url.toHttpUrlOrNull() ?: throw SyncException(Problem.NotWebDav))
        .also { if (requireHttps && !it.isHttps) throw SyncException(Problem.NotSecure) }
    private val root = segments(account.folder)
    private val credentials = Credentials.basic(account.user, account.password, Charsets.UTF_8)

    override var serverTime: Long? = null
        private set

    /** Checks that the address, the user and the password are right. Throws if not. */
    fun check() {
        send("PROPFIND", urlOf(emptyList(), isFolder = true), PROPERTIES, "Depth" to "0") { response ->
            if (response.code == 404 || response.code == 200) throw SyncException(Problem.NotWebDav)
            response.expect(MULTI_STATUS)
        }
    }

    override fun list(path: String): List<RemoteFile>? {
        val url = urlOf(root + segments(path), isFolder = true)
        return send("PROPFIND", url, PROPERTIES, "Depth" to "1") { response ->
            if (response.code == 404) return@send null
            response.expect(MULTI_STATUS)
            val depth = url.pathSegments.count { it.isNotEmpty() }
            WebDavXml.parse(response.bytes()).mapNotNull { entry ->
                // Servers answer with a path or with a whole address, and include the folder itself.
                val segments = url.resolve(entry.href)?.pathSegments?.filter { it.isNotEmpty() }
                if (segments == null || segments.size != depth + 1) return@mapNotNull null
                RemoteFile(segments.last(), entry.isFolder, entry.size, entry.modified?.let(::parseDate))
            }
        }
    }

    override fun get(path: String): ByteArray? = send("GET", urlOf(root + segments(path))) { response ->
        if (response.code == 404) return@send null
        response.expect(200)
        response.bytes(MAX_FILE)
    }

    override fun create(path: String, bytes: ByteArray): Boolean = put(path, bytes, overwrite = false)

    override fun replace(path: String, bytes: ByteArray) {
        put(path, bytes, overwrite = true)
    }

    /** Whoever reads it finds the old one or the new one, but never half of it. */
    private fun put(path: String, bytes: ByteArray, overwrite: Boolean): Boolean {
        val target = urlOf(root + segments(path))
        val temporary = urlOf(root + segments(path + UPLOADING))
        send("PUT", temporary, bytes.toRequestBody()) { it.expect(200, 201, 204) }
        val created = send("MOVE", temporary, null, "Destination" to target.toString(), "Overwrite" to if (overwrite) "T" else "F") {
            if (it.code == 412) false else { it.expect(201, 204); true }
        }
        if (!created) delete(path + UPLOADING)
        return created
    }

    override fun delete(path: String) {
        require(segments(path).isNotEmpty()) { "The whole folder is never deleted" }
        send("DELETE", urlOf(root + segments(path))) { it.expect(200, 202, 204, 404) }
    }

    override fun deleteIfEmpty() {
        if (root.isEmpty() || list("")?.isEmpty() != true) return
        send("DELETE", urlOf(root)) { it.expect(200, 202, 204, 404) }
    }

    override fun makeFolder(path: String) {
        val segments = root + segments(path)
        if (makeOne(segments)) return
        for (n in 1..segments.size) {
            if (!makeOne(segments.take(n))) throw SyncException(Problem.NotWebDav)
        }
    }

    /** False if the folder above does not exist. */
    private fun makeOne(segments: List<String>): Boolean =
        send("MKCOL", urlOf(segments, isFolder = true)) { response ->
            // 405: it already exists.
            if (response.code == 409 || response.code == 404) return@send false
            response.expect(201, 405)
            true
        }

    private fun urlOf(segments: List<String>, isFolder: Boolean = false): HttpUrl {
        val builder = base.newBuilder().query(null).fragment(null)
        if (base.pathSegments.last().isEmpty()) builder.removePathSegment(base.pathSize - 1)
        segments.forEach { builder.addPathSegment(it) }
        if (isFolder) builder.addPathSegment("")
        return builder.build()
    }

    private fun <T> send(
        method: String,
        url: HttpUrl,
        body: RequestBody? = null,
        vararg headers: Pair<String, String>,
        use: (Response) -> T,
    ): T {
        val request = Request.Builder().url(url).method(method, body).header("Authorization", credentials)
        headers.forEach { (name, value) -> request.header(name, value) }
        return httpClient.exchange(request.build()) { response ->
            response.header("Date")?.let(::parseDate)?.let { serverTime = it }
            use(response)
        }
    }

    private companion object {
        const val MULTI_STATUS = 207
        val PROPERTIES = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop>
            |<d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>
        """.trimMargin().toByteArray().toRequestBody()
    }
}

/** Largest file and largest answer of any other kind that are read, so that a faulty server cannot exhaust the memory. */
private const val MAX_FILE = 64L * 1024 * 1024
private const val MAX_ANSWER = 16L * 1024 * 1024 // Once understood, a list takes several times more.

fun Response.bytes(max: Long = MAX_ANSWER): ByteArray {
    val source = body.source()
    if (source.request(max + 1)) throw SyncException(Problem.ServerAltersFiles)
    return source.readByteArray()
}

/** Sends [request], and says in our terms why it could not be done. */
fun <T> OkHttpClient.exchange(request: Request, use: (Response) -> T): T = try {
    newCall(request).execute().use(use)
} catch (e: IOException) {
    // The other failures of a secure connection are cuts, like those of any other.
    val isCertificate = e.reasons().any { it is SSLPeerUnverifiedException || it is CertificateException }
    throw SyncException(if (isCertificate) Problem.BadCertificate else Problem.Offline, e)
}

/**
 * Its causes, and those of the other attempts: a server can have several addresses, and the
 * certificate may have been seen in one while another did not answer.
 */
private fun Throwable.reasons(): Sequence<Throwable> =
    generateSequence(this) { it.cause }.take(20).flatMap { sequenceOf(it) + it.suppressed.asSequence().flatMap { other -> other.reasons() } }

/** Throws what any code other than [codes] means. */
fun Response.expect(vararg codes: Int) {
    if (code in codes) return
    throw SyncException(
        when (code) {
            401, 403 -> Problem.AccessDenied
            423, 429, 502, 503, 504 -> Problem.ServerBusy
            413, 507 -> Problem.NoSpace
            in 200..399, 405, 501 -> Problem.NotWebDav
            else -> Problem.ServerError(code)
        },
    )
}

private fun parseDate(text: String): Long? = try {
    ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}
