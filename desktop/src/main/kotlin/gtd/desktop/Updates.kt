// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.sync.ask
import gtd.ui.UpdatesControl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Looks among the releases of the repository for a later version of this program, and only tells.
 * It counts from the moment that its file is there: the phone may have one before the computer.
 */
class Updates(
    private val home: Home,
    private val current: String = appVersion,
    private val file: String = if (isWindows) "windows.zip" else "linux.tar.gz",
    private val list: () -> String? = { ask(RELEASES).takeIf { it.code == 200 }?.text },
) : UpdatesControl {
    override var isOn by mutableStateOf(kept(SWITCH) != OFF)
        private set
    override var newer by mutableStateOf<String?>(null)
        private set
    private var left by mutableStateOf(kept(LEFT))

    override val page get() = "$REPOSITORY/releases" + newer?.let { "/tag/v$it" }.orEmpty()

    /** The new version, unless the person has already left that one for later. */
    val untold: String? get() = newer.takeIf { isOn && it != left }

    override fun turn(on: Boolean) {
        isOn = on
        if (!on) newer = null
        keep(SWITCH, if (on) "on" else OFF)
    }

    fun leaveForLater() {
        left = newer
        newer?.let { keep(LEFT, it) }
    }

    /** Asks now. Without a network, or if the answer is not understood, what was known stays. */
    fun look() {
        val found = runCatching { list()?.let(::latest) }.onFailure { println("New versions could not be looked for: $it") }.getOrNull() ?: return
        if (isOn) newer = found.takeIf { compare(it, current) > 0 }
    }

    /** The last version that has a file for this system. The answer comes from outside, so only plain numbers are taken. */
    private fun latest(answer: String): String? = Json.parseToJsonElement(answer).jsonArray.mapNotNull { one ->
        val release = one.jsonObject
        val version = release.getValue("tag_name").jsonPrimitive.content.removePrefix("v").takeIf(NUMBERS::matches) ?: return@mapNotNull null
        val files = release.getValue("assets").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }
        version.takeIf { "urdimbre-$version-$file" in files }
    }.maxWithOrNull(::compare)

    private fun compare(a: String, b: String): Int {
        val (one, other) = listOf(a, b).map { v -> v.split('.').map(String::toInt) }
        return (0 until maxOf(one.size, other.size)).firstNotNullOfOrNull { i ->
            (one.getOrElse(i) { 0 } compareTo other.getOrElse(i) { 0 }).takeIf { it != 0 }
        } ?: 0
    }

    private fun kept(name: String) = runCatching { home.file(name).readText() }.getOrNull()
    private fun keep(name: String, text: String) {
        runCatching { home.write(name, text.encodeToByteArray()) }.onFailure { println("$name could not be kept: $it") }
    }

    companion object {
        /** A day, in milliseconds. */
        const val EVERY = 24 * 60 * 60 * 1000L
        private const val REPOSITORY = "https://github.com/NOAFS/urdimbre"
        private const val RELEASES = "https://api.github.com/repos/NOAFS/urdimbre/releases?per_page=20"
        private const val SWITCH = "updates"
        private const val LEFT = "update-left"
        private const val OFF = "off"
        private val NUMBERS = Regex("""\d{1,5}(\.\d{1,5}){1,3}""")
    }
}
