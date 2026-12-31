// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the app is seen at once, which only depends on the room there is, be it a phone, a tablet or a computer. */
internal enum class Layout {
    /** One screen, with the tabs below and the menu hidden at the side. */
    NARROW,
    /** The menu is always in sight, with the tabs in it. */
    PANEL,
    /** Also with two screens side by side: what one looks through, and what one has opened of it. */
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

/** Whether this is what a wide window shows at the right until something is opened there. */
internal val LocalIsAside = staticCompositionLocalOf { false }

/** Measured as large as the app draws things, which may not be as the system does. */
@Composable
internal fun layoutNow(): Layout {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { Layout.of(size.width.toDp(), size.height.toDp()) }
}

/** Wider than this, lines are hard to follow from one end to the other. */
val WIDEST = 720.dp

/** In the middle, and never wider than what is easy to read. */
@Composable
fun Readable(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = WIDEST).fillMaxSize(), content = content) }

/**
 * The screen where one is or, if there is room, the two. Each side is always in the same place of the composition, so what is
 * half written is still there when the window changes, or a tablet is turned.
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
    val hasTwo = LocalLayout.current == Layout.TWO && (detail != null || list?.asksInTurn != true)
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Row(Modifier.widthIn(max = WIDEST * 2)) {
            if (hasTwo || detail == null) Readable(Modifier.weight(1f)) {
                Keeping(list?.toString() ?: tab.name) { Content(ui.list, tab, list) }
            }
            if (hasTwo) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (hasTwo || detail != null) Readable(Modifier.weight(1f)) {
                if (detail != null) Keeping(detail.toString()) { Content(ui, tab, detail) }
                else Keeping("beside ${list ?: tab}") {
                    CompositionLocalProvider(LocalIsAside provides true) { Aside(ui, tab.takeIf { list == null }) }
                }
            }
        }
    }
}

/** What is at the right while nothing is open there: the rest of [tab], or what goes best with it. */
@Composable
private fun Aside(ui: Ui, tab: Tab?) = when (tab) {
    Tab.TODAY -> TodayScreen(ui)
    Tab.CALENDAR -> CalendarDays(ui)
    Tab.NEXT -> if (ui.store.waiting > 0) InboxScreen(ui) else NothingOpen()
    Tab.REVIEW -> StatsScreen(ui)
    null -> NothingOpen()
}

@Composable
internal fun NothingOpen(text: String = t("Lo que abras se verá aquí.", "What you open will be seen here.")) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Text(
        text, Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
