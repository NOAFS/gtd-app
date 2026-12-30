// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private fun DrawScope.line(width: Float = 2f) =
    Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

/** A path on a grid of 24 by 24. */
private fun DrawScope.path(vararg points: Pair<Float, Float>) = Path().apply {
    val unit = size.width / 24
    points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * unit, y * unit) else lineTo(x * unit, y * unit) }
}

@Composable
fun CheckCircle(done: Boolean) {
    val fill = MaterialTheme.colorScheme.primary
    val mark = MaterialTheme.colorScheme.onPrimary
    val edge = MaterialTheme.colorScheme.outline
    Canvas(Modifier.size(24.dp)) {
        if (done) {
            drawCircle(fill)
            drawPath(path(7f to 12.5f, 10.5f to 16f, 17f to 8.5f), mark, style = line())
        } else {
            drawCircle(edge, radius = size.minDimension / 2 - 1.dp.toPx(), style = line(1.75f))
        }
    }
}

@Composable
fun PlusIcon() = Lines(listOf(12f to 5f, 12f to 19f), listOf(5f to 12f, 19f to 12f))

@Composable
fun MinusIcon() = Lines(listOf(5f to 12f, 19f to 12f))

@Composable
fun CheckIcon() = Lines(listOf(5f to 12.5f, 10f to 17.5f, 19f to 7f))

@Composable
fun BackIcon() = Lines(listOf(15f to 5f, 8f to 12f, 15f to 19f))

@Composable
fun ForwardIcon() = Lines(listOf(9f to 5f, 16f to 12f, 9f to 19f))

@Composable
fun CloseIcon() = Lines(listOf(6f to 6f, 18f to 18f), listOf(18f to 6f, 6f to 18f))

@Composable
fun ExpandIcon(open: Boolean) =
    if (open) Lines(listOf(6f to 15f, 12f to 9f, 18f to 15f)) else Lines(listOf(6f to 9f, 12f to 15f, 18f to 9f))

@Composable
fun LinesIcon() = Lines(listOf(5f to 9f, 19f to 9f), listOf(5f to 15f, 19f to 15f))

@Composable
fun MenuIcon() = Lines(listOf(4f to 7f, 20f to 7f), listOf(4f to 12f, 20f to 12f), listOf(4f to 17f, 20f to 17f))

@Composable
fun MoreIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        for (y in listOf(6f, 12f, 18f)) drawCircle(color, 1.8f.dp.toPx(), Offset(size.width / 2, size.height * y / 24))
    }
}

@Composable
fun TabIcon(tab: Tab) = when (tab) {
    Tab.TODAY -> Drawn { color ->
        drawCircle(color, radius = size.minDimension * 0.4f, style = line())
        drawPath(path(8f to 12.5f, 11f to 15.5f, 16f to 9f), color, style = line())
    }
    Tab.CALENDAR -> Drawn { color ->
        val u = size.width / 24
        drawRoundRect(color, Offset(4 * u, 5 * u), Size(16 * u, 15 * u), CornerRadius(2 * u), line())
        for ((x1, y1, x2, y2) in listOf(listOf(4f, 10f, 20f, 10f), listOf(8.5f, 3f, 8.5f, 6.5f), listOf(15.5f, 3f, 15.5f, 6.5f))) {
            drawPath(path(x1 to y1, x2 to y2), color, style = line())
        }
    }
    Tab.NEXT -> Lines(listOf(4f to 7f, 20f to 7f), listOf(4f to 12f, 20f to 12f), listOf(4f to 17f, 13f to 17f))
    Tab.REVIEW -> Drawn { color ->
        val u = size.width / 24
        drawArc(color, 300f, 300f, false, Offset(4 * u, 4 * u), Size(16 * u, 16 * u), style = line())
        drawPath(path(16f to 2.5f, 16.5f to 6f, 13f to 7f), color, style = line())
        drawPath(path(12f to 8.5f, 12f to 12.5f, 15f to 14f), color, style = line())
    }
}

@Composable
fun SearchIcon() = Drawn { color ->
    val u = size.width / 24
    drawCircle(color, 6.5f * u, Offset(10.5f * u, 10.5f * u), style = line())
    drawPath(path(15.5f to 15.5f, 20f to 20f), color, style = line())
}

/** A moon. */
@Composable
fun RestIcon() = Drawn { color ->
    val u = size.width / 24
    val moon = Path().apply {
        moveTo(19.5f * u, 14.5f * u)
        cubicTo(13f * u, 17f * u, 7.5f * u, 11f * u, 10f * u, 4.5f * u)
        cubicTo(6.5f * u, 5.5f * u, 4f * u, 8.6f * u, 4f * u, 12.2f * u)
        cubicTo(4f * u, 16.5f * u, 7.5f * u, 20f * u, 11.8f * u, 20f * u)
        cubicTo(15.4f * u, 20f * u, 18.5f * u, 17.8f * u, 19.5f * u, 14.5f * u)
        close()
    }
    drawPath(moon, color, style = line())
}

@Composable
fun SettingsIcon() = Drawn { color ->
    val u = size.width / 24
    for ((y, x) in listOf(7.5f to 15.5f, 16.5f to 8.5f)) {
        drawCircle(color, 2.5f * u, Offset(x * u, y * u), style = line())
        drawPath(path(4f to y, x - 2.5f to y), color, style = line())
        drawPath(path(x + 2.5f to y, 20f to y), color, style = line())
    }
}

@Composable
fun EyeIcon() = Drawn { color ->
    val u = size.width / 24
    val eye = Path().apply {
        moveTo(3f * u, 12f * u)
        cubicTo(7f * u, 4.5f * u, 17f * u, 4.5f * u, 21f * u, 12f * u)
        cubicTo(17f * u, 19.5f * u, 7f * u, 19.5f * u, 3f * u, 12f * u)
        close()
    }
    drawPath(eye, color, style = line())
    drawCircle(color, 2.75f * u, Offset(12f * u, 12f * u), style = line())
}

@Composable
private fun Drawn(draw: DrawScope.(Color) -> Unit) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) { draw(color) }
}

@Composable
private fun Lines(vararg lines: List<Pair<Float, Float>>) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) { for (l in lines) drawPath(path(*l.toTypedArray()), color, style = line()) }
}
