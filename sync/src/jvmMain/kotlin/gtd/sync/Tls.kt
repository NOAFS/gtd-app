// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.IOException
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import okhttp3.ConnectionSpec
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.TlsVersion
import org.conscrypt.Conscrypt

/** ML-KEM-768 together with X25519: whoever wants to open it has to break both. */
private const val HYBRID = "X25519MLKEM768"

/** What the server would have to know and does not. */
private class NotPostQuantumException : IOException("The connection is not post-quantum")

/**
 * For everything that leaves the device, also what other modules ask of the server. Which one it is
 * depends on [PostQuantum.isRequired], so it is asked for each time and never kept.
 */
val httpClient: OkHttpClient get() = if (PostQuantum.isRequired) strict else usual

private val usual by lazy { client(trusted(), isStrict = false) }

/** Another one, because it must not use a connection that the usual one left open. */
private val strict by lazy { client(trusted(), isStrict = true) }

/** The certificates that the system trusts, whatever makes the connections. */
private fun trusted(): X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()

/** For the tests, which have certificates of their own. The rest uses [httpClient]. */
fun client(trusted: X509TrustManager, isStrict: Boolean): OkHttpClient {
    val builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // The others begin again with each byte, and a server could hold the phone for ever with them.
        .callTimeout(15, TimeUnit.MINUTES)
        // A redirection could take the password somewhere else.
        .followRedirects(false)
        .followSslRedirects(false)
        // Before anything of the request leaves.
        .addNetworkInterceptor(Interceptor { chain ->
            val socket = chain.connection()?.socket() as? SSLSocket
            val isHybrid = socket != null && Conscrypts.groupOf(socket) == HYBRID
            if (socket != null) PostQuantum.isConnected = isHybrid
            if (isStrict && !isHybrid) throw NotPostQuantumException()
            chain.proceed(chain.request())
        })
    Conscrypts.context(trusted)?.let { context ->
        val factory = context.socketFactory
        // Without this it proposes the hybrid one first, and the classical ones for older servers.
        if (isStrict) Conscrypt.setNamedGroups(factory, arrayOf(HYBRID))
        builder.sslSocketFactory(factory, trusted)
    }
    // Older versions agree on the key in ways that are never post-quantum.
    if (isStrict) builder.connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.RESTRICTED_TLS).tlsVersions(TlsVersion.TLS_1_3).build()))
    return builder.build()
}

/**
 * Conscrypt goes inside each program, because neither Android before 18 nor Java 21 offer
 * post-quantum connections by themselves. It has a part for each kind of processor: where there is
 * none, connections are those of the system, and requiring post-quantum ones fails.
 */
private object Conscrypts {
    private val provider = try {
        Conscrypt.newProvider()
    } catch (e: LinkageError) {
        println("Without Conscrypt: $e")
        null
    }

    fun context(trusted: X509TrustManager): SSLContext? =
        provider?.let { SSLContext.getInstance("TLS", it).apply { init(null, arrayOf(understanding(trusted)), null) } }

    fun groupOf(socket: SSLSocket): String? = if (provider != null && Conscrypt.isConscrypt(socket)) Conscrypt.getGroupName(socket) else null
}

/**
 * With TLS 1.3 the certificate no longer depends on how the key is agreed on. Conscrypt calls that
 * "GENERIC" and Java "UNKNOWN", and Java refuses every certificate signed by an authority if it is told
 * the first one. Android understands it, so there nothing changes.
 */
private fun understanding(trusted: X509TrustManager): X509TrustManager =
    if (trusted is X509ExtendedTrustManager && System.getProperty("java.vm.name") != "Dalvik") JavaTrust(trusted) else trusted

/** Only changes that word: [java] checks everything, also the name of the server when it is asked to. */
private class JavaTrust(private val java: X509ExtendedTrustManager) : X509ExtendedTrustManager() {
    private fun named(type: String) = if (type == "GENERIC") "UNKNOWN" else type

    override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) = java.checkServerTrusted(chain, named(type))
    override fun checkServerTrusted(chain: Array<X509Certificate>, type: String, socket: Socket?) = java.checkServerTrusted(chain, named(type), socket)
    override fun checkServerTrusted(chain: Array<X509Certificate>, type: String, engine: SSLEngine?) = java.checkServerTrusted(chain, named(type), engine)
    override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = java.checkClientTrusted(chain, type)
    override fun checkClientTrusted(chain: Array<X509Certificate>, type: String, socket: Socket?) = java.checkClientTrusted(chain, type, socket)
    override fun checkClientTrusted(chain: Array<X509Certificate>, type: String, engine: SSLEngine?) = java.checkClientTrusted(chain, type, engine)
    override fun getAcceptedIssuers(): Array<X509Certificate> = java.acceptedIssuers
}

/** Whether what failed is that the server cannot make a connection like the ones that are required. */
internal fun isForLackOfPostQuantum(e: Throwable): Boolean =
    e is NotPostQuantumException || e is SSLException && REFUSALS.any { it in e.message.orEmpty() }

/**
 * How servers say that they share nothing with this device. They only mean that with a client that
 * proposes nothing else: with the usual one they are failures like any other.
 */
private val REFUSALS = listOf("ALERT_HANDSHAKE_FAILURE", "ALERT_PROTOCOL_VERSION", "ALERT_INSUFFICIENT_SECURITY", "ALERT_ILLEGAL_PARAMETER", "UNSUPPORTED_PROTOCOL", "WRONG_CURVE")

class Answer(val code: Int, val text: String)

/** What [url] answers to whoever has [token], or to anybody without one. Throws [SyncException] if it cannot be reached. */
fun ask(url: String, token: String? = null): Answer =
    httpClient.exchange(Request.Builder().url(url).apply { if (token != null) header("Authorization", "Bearer $token") }.build()) { Answer(it.code, it.bytes(MAX_FILE).decodeToString()) }
