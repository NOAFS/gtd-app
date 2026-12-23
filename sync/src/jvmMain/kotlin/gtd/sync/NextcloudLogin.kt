// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Connects to Nextcloud through its own page in the browser (Login Flow v2). The app never sees
 * the user's password: it gets one of its own, which can be withdrawn from Nextcloud's settings.
 */
class NextcloudLogin private constructor(
    private val server: HttpUrl,
    /** Address to open in the browser. */
    val browserUrl: String,
    private val poll: HttpUrl,
    private val token: String,
    private val deviceName: String,
) {
    /** The account once the user has accepted in the browser, or null if not yet. */
    fun finish(folder: String): Account? {
        val request = Request.Builder().url(poll).header("User-Agent", deviceName)
            .post(FormBody.Builder().add("token", token).build()).build()
        val answer = httpClient.exchange(request) { response ->
            if (response.code == 404) return@exchange null
            response.expect(200)
            decode<Granted>(response.bytes())
        } ?: return null
        val files = filesOf(answer.loginName, answer.appPassword)
        return Account(files.toString(), answer.loginName, answer.appPassword, folder)
    }

    /** The user can log in with an e-mail address, but the path uses their internal name. */
    private fun filesOf(user: String, password: String): HttpUrl {
        val dav = server.newBuilder().addPathSegments("remote.php/dav/").build()
        val request = Request.Builder().url(dav).method("PROPFIND", PRINCIPAL)
            .header("Authorization", Credentials.basic(user, password, Charsets.UTF_8)).header("Depth", "0").build()
        val principal = httpClient.exchange(request) { response ->
            response.expect(207)
            WebDavXml.parse(response.bytes()).firstNotNullOfOrNull { it.principal }
        }
        val id = principal?.let(dav::resolve)?.pathSegments?.lastOrNull { it.isNotEmpty() } ?: user
        return server.newBuilder().addPathSegments("remote.php/dav/files").addPathSegment(id).addPathSegment("").build()
    }

    @Serializable
    private data class Start(val poll: Poll, val login: String)

    @Serializable
    private data class Poll(val token: String, val endpoint: String)

    @Serializable
    private data class Granted(val loginName: String, val appPassword: String)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val PRINCIPAL = """<d:propfind xmlns:d="DAV:"><d:prop><d:current-user-principal/></d:prop></d:propfind>"""
            .toByteArray().toRequestBody()

        /** [address] as the user writes it. [deviceName] is what Nextcloud will show in its list. */
        fun start(address: String, deviceName: String, requireHttps: Boolean = true): NextcloudLogin {
            val server = serverOf(address, requireHttps)
            // A header only admits these characters, and the name of a phone can bring any.
            val name = deviceName.filter { it in ' '..'~' }
            val request = Request.Builder().url(server.newBuilder().addPathSegments("index.php/login/v2").build())
                .header("User-Agent", name).post(ByteArray(0).toRequestBody()).build()
            val start = httpClient.exchange(request) { response ->
                if (response.code == 404) throw SyncException(Problem.NotWebDav)
                response.expect(200)
                decode<Start>(response.bytes())
            }
            return NextcloudLogin(
                server, onServer(server, start.login).toString(), onServer(server, start.poll.endpoint),
                start.poll.token, name,
            )
        }

        /**
         * Servers behind a proxy often answer with http or with their internal name, and a dishonest
         * one could send us elsewhere. Only the path is taken from the answer.
         */
        private fun onServer(server: HttpUrl, address: String): HttpUrl {
            val url = address.toHttpUrlOrNull() ?: throw SyncException(Problem.NotWebDav)
            return server.newBuilder().encodedPath(url.encodedPath).encodedQuery(url.encodedQuery).build()
        }

        internal fun serverOf(address: String, requireHttps: Boolean = true): HttpUrl {
            val clean = address.trim()
            val withScheme = if (hasScheme(clean)) clean else "https://$clean"
            val url = withScheme.toHttpUrlOrNull() ?: throw SyncException(Problem.NotWebDav)
            if (requireHttps && !url.isHttps) throw SyncException(Problem.NotSecure)
            // People paste whatever the browser shows, such as .../index.php/apps/files/
            val path = url.pathSegments.takeWhile { it !in setOf("index.php", "apps", "login", "remote.php", "") }
            return url.newBuilder().encodedPath("/").query(null).fragment(null).username("").password("")
                .apply { path.forEach { addPathSegment(it) } }.build()
        }

        private fun hasScheme(address: String) = runCatching { URI(address).scheme != null && "://" in address }
            .getOrDefault(false)

        private inline fun <reified T> decode(bytes: ByteArray): T = try {
            json.decodeFromString<T>(bytes.decodeToString())
        } catch (e: SerializationException) {
            throw SyncException(Problem.NotWebDav, e)
        }
    }
}
