// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the app is seen at once, which only depends on the room there is, be it a phone, a tablet or a computer. */
internal enum class Layout {
    /** One screen, with the tabs below and the menu hidden at the side. */
    NARROW,
    /** The menu is always in sight, with the tabs in it. */
    PANEL,
    /** Also with what one opens in a panel at the right, without leaving the list. */
    TWO;

    companion object {
        /** A phone on its side is wide enough, but so low that it needs all its height for one screen. */
        fun of(width: Dp, height: Dp) = when {
            width < 840.dp || height < 480.dp -> NARROW
            width < 1040.dp -> PANEL
            else -> TWO
        }
    }
}

internal val LocalLayout = staticCompositionLocalOf { Layout.NARROW }

/** Whether there is room for each thing in only one line, with where it belongs and its time at the right. */
internal val LocalIsRoomy = staticCompositionLocalOf { false }

/** Whether lines tell things apart, instead of the blocks of a phone. */
internal val isWide: Boolean @Composable get() = LocalLayout.current != Layout.NARROW

/** In a wide window, a thin line below each row. */
@Composable
internal fun Modifier.underlined(): Modifier {
    if (!isWide) return this
    val color = MaterialTheme.colorScheme.outlineVariant
    return drawBehind {
        val y = size.height - 0.5.dp.toPx()
        drawLine(color, Offset(SIDE.toPx(), y), Offset(size.width - SIDE.toPx(), y), 1.dp.toPx())
    }
}

private val SIDE = 20.dp

/** Measured as large as the app draws things, which may not be as the system does. */
@Composable
internal fun layoutNow(): Layout {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { Layout.of(size.width.toDp(), size.height.toDp()) }
}

/** Wider than this, lines are hard to follow from one end to the other. */
val WIDEST = 720.dp

/** The same for the month and its days, which have a lot to put side by side. */
private val WIDEST_CALENDAR = 1240.dp

/** With less than this, what goes at the right of a name would leave it no room. */
private val ROOMY = 540.dp

/** In the middle, and never wider than what is easy to read. */
@Composable
fun Readable(modifier: Modifier = Modifier, widest: Dp = WIDEST, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = widest).fillMaxSize(), content = content) }

/**
 * The screen where one is and, if there is room, what is opened from it in a panel at the right. Each is always in the same
 * place of the composition, so what is half written is still there when the window changes, or a tablet is turned.
 */
@Composable
internal fun Places(ui: Ui) {
    val nav = ui.nav
    val saved = rememberSaveableStateHolder()
    // Each place keeps its own scroll and open groups while one goes further in and back.
    @Composable
    fun Keeping(name: String, content: @Composable () -> Unit) = saved.SaveableStateProvider(name) { key(name) { content() } }

    val tab = nav.tab
    val detail = nav.detail
    val list = nav.listRoute
    val layout = LocalLayout.current
    val density = LocalDensity.current
    val window = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val room = if (layout == Layout.NARROW) window else window - menuWidth()
    val hasMonth = list == null && tab == Tab.CALENDAR
    // Only the calendar has something there before anything is opened: the days of its month.
    val hasTwo = layout == Layout.TWO && (detail != null || hasMonth)
    val panel = (room * 0.34f).coerceIn(360.dp, 480.dp)
    // The room is for the letters, so larger ones need more.
    val isRoomy = layout != Layout.NARROW && minOf(room - if (hasTwo) panel else 0.dp, WIDEST) / density.fontScale >= ROOMY
    Row(Modifier.fillMaxSize()) {
        if (hasTwo || detail == null) Readable(Modifier.weight(1f), if (hasMonth) WIDEST_CALENDAR else WIDEST) {
            CompositionLocalProvider(LocalIsRoomy provides isRoomy) { Keeping(list?.toString() ?: tab.name) { Content(ui.list, tab, list) } }
        }
        if (hasTwo) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (hasTwo || detail != null) Surface(
            if (hasTwo) Modifier.width(panel) else Modifier.weight(1f),
            color = if (hasTwo) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.background,
        ) {
            Readable {
                CompositionLocalProvider(LocalIsRoomy provides (isRoomy && !hasTwo)) {
                    if (detail != null) Keeping(detail.toString()) { Content(ui, tab, detail) } else Keeping("days") { CalendarDays(ui) }
                }
            }
        }
    }
}
