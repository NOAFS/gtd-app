// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where a block begins and ends among the things of a screen. What is before the first goes without a block. */
private enum class Edge { TITLE, START, END }

private val MARGIN = 12.dp
private val INSIDE = 8.dp
private val RADIUS = 16.dp

/** For the title of a block: it stays out, and what follows goes in. */
internal val Modifier.blockTitle: Modifier get() = layoutId(Edge.TITLE)

/** For what ends a block and stays out of it, such as the main button of a screen. */
internal val Modifier.afterBlock: Modifier get() = layoutId(Edge.END)

/** What follows goes in a block of its own, without a title. */
@Composable
fun NewBlock() = Spacer(Modifier.layoutId(Edge.START).height(12.dp))

private fun DrawScope.block(fill: Color, line: Color, top: Float, height: Float) {
    val radius = CornerRadius(RADIUS.toPx())
    drawRoundRect(fill, Offset(0f, top), Size(size.width, height), radius)
    val half = 0.5.dp.toPx()
    drawRoundRect(line, Offset(half, top + half), Size(size.width - 2 * half, height - 2 * half), radius, style = Stroke(2 * half))
}

/** A column in which what follows each title is seen together, in a block of its own. In a wide window, only below its title. */
@Composable
fun Blocks(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val isFlat = isWide
    val fill = MaterialTheme.colorScheme.surfaceContainerLow
    val line = MaterialTheme.colorScheme.outlineVariant
    // Written while placing and read while drawing, which comes after.
    val blocks = remember { ArrayList<IntRange>() }
    Layout(
        content,
        if (isFlat) modifier else modifier.drawBehind {
            val margin = MARGIN.toPx()
            inset(margin, 0f) { for (b in blocks) block(fill, line, b.first.toFloat(), (b.last - b.first).toFloat()) }
        },
    ) { measurables, constraints ->
        val margin = if (isFlat) 0 else MARGIN.roundToPx()
        val inside = if (isFlat) 0 else INSIDE.roundToPx()
        val whole = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val narrow = whole.copy(maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0))
        var isInside = false
        val placed = measurables.map { m ->
            val edge = m.layoutId as? Edge
            if (edge != null) isInside = edge != Edge.END
            val inBlock = isInside && edge == null
            Triple(m.measure(if (inBlock) narrow else whole), edge, inBlock)
        }
        blocks.clear()
        val tops = IntArray(placed.size)
        var y = 0
        var start = -1
        fun close() {
            if (start < 0) return
            y += inside
            blocks += start..y
            y += inside
            start = -1
        }
        placed.forEachIndexed { i, (it, _, inBlock) ->
            if (!inBlock) close()
            else if (start < 0 && it.height > 0) {
                start = y
                y += inside
            }
            tops[i] = y
            y += it.height
        }
        close()
        layout(constraints.maxWidth, y.coerceAtLeast(constraints.minHeight)) {
            placed.forEachIndexed { i, (it, _, inBlock) -> it.placeRelative(if (inBlock) margin else 0, tops[i]) }
        }
    }
}

/** Below a block that is followed by another one without a title between them, as much as [NewBlock] leaves. */
val NO_TITLE_BETWEEN = 20.dp

/** The same for one row of a long list, which only knows whether it is the first or the last of its block. */
@Composable
fun InBlock(isFirst: Boolean, isLast: Boolean, below: Dp = INSIDE, content: @Composable () -> Unit) {
    if (isWide) return Box(Modifier.fillMaxWidth()) { content() }
    val fill = MaterialTheme.colorScheme.surfaceContainerLow
    val line = MaterialTheme.colorScheme.outlineVariant
    val top = if (isFirst) RADIUS else 0.dp
    val bottom = if (isLast) RADIUS else 0.dp
    Box(
        Modifier.fillMaxWidth().padding(start = MARGIN, end = MARGIN, bottom = if (isLast) below else 0.dp)
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .drawBehind {
                // The corners of a side that goes on fall outside, where they are cut.
                val more = 2 * RADIUS.toPx()
                val from = if (isFirst) 0f else -more
                block(fill, line, from, size.height - from + if (isLast) 0f else more)
            }
            .padding(top = if (isFirst) INSIDE else 0.dp, bottom = if (isLast) INSIDE else 0.dp),
    ) { content() }
}
