// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** How big everything is, in hundredths of the usual size. It is not synchronised: each screen is different. */
interface ZoomControl {
    val percent: Int
    fun choose(new: Int)

    companion object {
        const val USUAL = 100
        val ALL = listOf(70, 80, 90, USUAL, 110, 125, 150)

        /** What was kept, or the usual one if it cannot be understood. */
        fun read(kept: String?): Int = kept?.toIntOrNull()?.takeIf { it in ALL } ?: USUAL
    }
}

/** The next one, bigger or smaller. At the end it stays. */
fun ZoomControl.step(bigger: Boolean) {
    val next = if (bigger) ZoomControl.ALL.firstOrNull { it > percent } else ZoomControl.ALL.lastOrNull { it < percent }
    if (next != null) choose(next)
}

/** For where the system does not do it. On Android it would leave the dialogs out: see Zoom in the app. */
@Composable
fun Zoomed(percent: Int, content: @Composable () -> Unit) {
    val usual = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(usual.density * percent / 100, usual.fontScale), content = content)
}
