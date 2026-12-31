// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import gtd.ui.ZoomControl

/** How big everything is on this computer. It is apart from the data, because it is needed before they are open. */
class DesktopZoom(private val home: Home) : ZoomControl {
    override var percent by mutableIntStateOf(ZoomControl.read(runCatching { home.file(FILE).readText() }.getOrNull()))
        private set

    override fun choose(new: Int) {
        percent = new
        runCatching { home.write(FILE, "$new".encodeToByteArray()) }.onFailure { println("The size could not be kept: $it") }
    }

    private companion object {
        const val FILE = "zoom"
    }
}
