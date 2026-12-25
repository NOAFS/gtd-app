// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.collectLatest

/** What scrolls a screen, for what has to scroll it while something is dragged. */
internal class PageScroll(val state: ScrollState) {
    var view: LayoutCoordinates? = null
}

internal val LocalPageScroll = staticCompositionLocalOf<PageScroll?> { null }

/** How near to an edge the finger makes the screen scroll, and how fast at the edge itself, for each second. */
private val EDGE = 96.dp
private val FASTEST = 1200.dp

/** What is being dragged in a list. Nothing changes in the list itself until it is let go. */
private class Dragging {
    var key by mutableStateOf<String?>(null)
    /** How far it is from where it was in the list, and where the finger is in what is seen of the screen. */
    var offset by mutableFloatStateOf(0f)
    var finger by mutableFloatStateOf(0f)
    private var started = 0f
    val heights = mutableStateMapOf<String, Int>()

    fun start(which: String, at: Float) {
        offset = 0f
        finger = at
        started = at
        key = which
    }

    /**
     * How fast to scroll something this [height], from -1, up, to 1, down. What is taken near an edge
     * does not scroll until it goes towards it.
     */
    fun speed(height: Int, edge: Float): Float = when {
        key == null || height == 0 -> 0f
        finger < edge && finger < started -> ((finger - edge) / edge).coerceAtLeast(-1f)
        finger > height - edge && finger > started -> ((finger - (height - edge)) / edge).coerceAtMost(1f)
        else -> 0f
    }

    fun topOf(keys: List<String>, at: Int): Float = (0..<at).sumOf { heights[keys[it]] ?: 0 }.toFloat()

    /** It takes the place of another when its edge goes past the middle of it. */
    fun target(keys: List<String>, from: Int): Int {
        val top = topOf(keys, from) + offset
        val bottom = top + (heights[keys[from]] ?: 0)
        fun middle(i: Int) = topOf(keys, i) + (heights[keys[i]] ?: 0) / 2f
        return from - (0..<from).count { top < middle(it) } + (from + 1..keys.lastIndex).count { bottom > middle(it) }
    }
}

/**
 * Rows that the person puts in order by dragging them by their lines, and the screen scrolls when they get near its edges.
 * Touching the lines offers the same without dragging, for a keyboard or a screen reader. [onMove] is told once, at the end.
 */
@Composable
internal fun <T> Sortable(
    items: List<T>,
    keyOf: (T) -> String,
    nameOf: (T) -> String,
    onMove: (from: Int, to: Int) -> Unit,
    row: @Composable RowScope.(at: Int, item: T) -> Unit,
) {
    val keys = items.map(keyOf)
    val now by rememberUpdatedState(keys)
    val move by rememberUpdatedState(onMove)
    val dragging = remember { Dragging() }
    val page = LocalPageScroll.current
    val density = LocalDensity.current
    // It is -1 when nothing is dragged, and also if another phone has just deleted it.
    val from = keys.indexOf(dragging.key)

    LaunchedEffect(page, density) {
        if (page == null) return@LaunchedEffect
        val edge = with(density) { EDGE.toPx() }
        val fastest = with(density) { FASTEST.toPx() }
        snapshotFlow { dragging.speed(page.view?.takeIf { it.isAttached }?.size?.height ?: 0, edge) }.collectLatest { speed ->
            if (speed == 0f) return@collectLatest
            var last = withFrameNanos { it }
            // Until there is no more, or the finger moves.
            while (true) {
                val time = withFrameNanos { it }
                val scrolled = page.state.dispatchRawDelta(speed * fastest * (time - last) / 1_000_000_000f)
                if (scrolled == 0f && time > last) break
                last = time
                dragging.offset += scrolled
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        val to = if (from < 0) -1 else dragging.target(keys, from)
        items.forEachIndexed { i, item ->
            val id = keys[i]
            key(id) {
                val isDragged = i == from
                // Where it would be if it were let go now.
                val at = if (isDragged) to else if (from >= 0 && i in from + 1..to) i - 1 else if (from >= 0 && i in to..<from) i + 1 else i
                val fill = MaterialTheme.colorScheme.surfaceContainerHigh
                Row(
                    Modifier.fillMaxWidth().zIndex(if (isDragged) 1f else 0f)
                        .onSizeChanged { dragging.heights[id] = it.height }
                        .graphicsLayer {
                            val height = (dragging.heights[dragging.key] ?: 0).toFloat()
                            translationY = when {
                                from < 0 -> 0f
                                isDragged -> {
                                    val top = dragging.topOf(keys, i)
                                    dragging.offset.coerceIn(-top, dragging.topOf(keys, keys.size) - top - height)
                                }
                                else -> (at - i) * height
                            }
                        }
                        .drawBehind { if (isDragged) drawRoundRect(fill, cornerRadius = CornerRadius(12.dp.toPx())) }
                        .heightIn(min = 52.dp).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row(at, item)
                    if (items.size > 1) Handle(
                        nameOf(item), i, items.lastIndex, { new -> onMove(i, new) },
                        onStart = { y -> dragging.start(id, y - (page?.view?.takeIf { it.isAttached }?.positionInRoot()?.y ?: 0f)) },
                        onDrag = { by ->
                            dragging.offset += by
                            dragging.finger += by
                        },
                        onEnd = {
                            val at = now.indexOf(dragging.key)
                            val new = if (at < 0) at else dragging.target(now, at)
                            dragging.key = null
                            if (new != at) move(at, new)
                        },
                        onCancel = { dragging.key = null },
                    )
                }
            }
        }
    }
}

/** What a row is dragged by. Touching it opens a menu with the same moves. */
@Composable
private fun Handle(
    name: String,
    at: Int,
    last: Int,
    onMove: (Int) -> Unit,
    onStart: (yInRoot: Float) -> Unit,
    onDrag: (Float) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    var where by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    Box(
        Modifier.size(48.dp).clip(CircleShape).onGloballyPositioned { where = it }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { point -> start((where?.positionInRoot()?.y ?: 0f) + point.y) },
                    onDragEnd = { end() }, onDragCancel = { cancel() },
                ) { change, by ->
                    change.consume()
                    drag(by)
                }
            }
            .clickable(role = Role.Button) { isOpen = true }
            .semantics { contentDescription = t("Cambiar de sitio $name", "Move $name") },
        contentAlignment = Alignment.Center,
    ) {
        LinesIcon()
        DropdownMenu(isOpen, { isOpen = false }) {
            with(MenuScope { isOpen = false }) {
                if (at > 0) Item(t("Subir", "Move up")) { onMove(at - 1) }
                if (at < last) Item(t("Bajar", "Move down")) { onMove(at + 1) }
                if (at > 1) Item(t("Al principio", "To the top")) { onMove(0) }
                if (at < last - 1) Item(t("Al final", "To the bottom")) { onMove(last) }
            }
        }
    }
}
