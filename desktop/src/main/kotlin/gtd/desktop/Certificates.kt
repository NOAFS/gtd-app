// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

private const val PROPERTY = "javax.net.ssl.trustStore"
private const val PASSWORD = "changeit"

/**
 * Java brings its own list of certificates and does not look at the ones of the system, where people
 * add that of their home server. Has to be called before the first connection.
 */
fun trustWhatTheSystemTrusts(home: Home) {
    if (System.getProperty(PROPERTY) != null) return
    try {
        val system = if (isWindows) ofWindows() else ofLinux()
        if (system.isEmpty()) return
        // Windows downloads the usual ones only when it needs them, so there they are added to Java's.
        val all = if (isWindows) ofJava() + system else system
        val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        all.distinct().forEachIndexed { i, certificate -> store.setCertificateEntry("c$i", certificate) }
        val bytes = ByteArrayOutputStream().also { store.store(it, PASSWORD.toCharArray()) }.toByteArray()
        home.write("certificates.p12", bytes)
        System.setProperty("javax.net.ssl.trustStoreType", "PKCS12")
        System.setProperty("javax.net.ssl.trustStorePassword", PASSWORD)
        System.setProperty(PROPERTY, home.file("certificates.p12").path)
    } catch (e: Exception) {
        println("The certificates of the system cannot be read, so Java's are used: $e")
    }
}

private fun KeyStore.certificates() = aliases().asSequence().mapNotNull { getCertificate(it) as? X509Certificate }.toList()

private fun ofWindows() = listOf("Windows-ROOT", "Windows-ROOT-LOCALMACHINE").flatMap { type ->
    runCatching { KeyStore.getInstance(type).apply { load(null, null) }.certificates() }.getOrDefault(emptyList())
}

private fun ofJava() = KeyStore.getInstance(File(System.getProperty("java.home"), "lib/security/cacerts"), PASSWORD.toCharArray()).certificates()

/** Debian and Arch, Fedora, openSUSE. */
private fun ofLinux(): List<X509Certificate> {
    val file = listOf("/etc/ssl/certs/ca-certificates.crt", "/etc/pki/tls/certs/ca-bundle.crt", "/etc/ssl/ca-bundle.pem")
        .map(::File).firstOrNull { it.canRead() } ?: return emptyList()
    return file.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificates(it) }.filterIsInstance<X509Certificate>()
}
