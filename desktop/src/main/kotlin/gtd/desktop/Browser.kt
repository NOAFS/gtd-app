// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.ui.platform.UriHandler
import java.awt.Desktop
import java.net.URI
import java.util.concurrent.TimeUnit.SECONDS
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** Opens web pages. Java alone cannot on many Linux desktops. [onFailure] gets what could not be opened. */
class Browser(private val onFailure: (String) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        // Nothing else has a reason to be opened, and the address comes from a server.
        if (runCatching { URI(uri).scheme }.getOrNull() !in setOf("https", "http")) return onFailure(uri)
        thread(isDaemon = true, name = "browser") {
            if (!(isWindows && withJava(uri)) && !withSystem(uri) && !withJava(uri)) SwingUtilities.invokeLater { onFailure(uri) }
        }
    }

    private fun withSystem(uri: String) = !isWindows && runCatching {
        val process = ProcessBuilder("xdg-open", uri).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        // With some browsers it does not end until they are closed.
        !process.waitFor(5, SECONDS) || process.exitValue() == 0
    }.getOrDefault(false)

    private fun withJava(uri: String) = runCatching { Desktop.getDesktop().browse(URI(uri)) }.isSuccess
}
