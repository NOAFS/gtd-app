// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The colour of the app, as degrees around the wheel of colours. Without them it is grey. */
data class Accent(val hue: Int?) {
    override fun toString() = hue?.toString() ?: "grey"

    companion object {
        /** The one of the icon, and the one that the colours of the app are written in. */
        val TERRACOTTA = Accent(12)
        val GREEN = Accent(168)
        val BLUE = Accent(214)
        val PURPLE = Accent(265)
        val PINK = Accent(328)
        val RED = Accent(4)
        val ORANGE = Accent(26)
        val GREY = Accent(null)

        fun read(text: String?): Accent? = if (text == "grey") GREY else text?.toIntOrNull()?.takeIf { it in 0..359 }?.let(::Accent)
    }
}

private fun named() = listOf(
    Accent.TERRACOTTA to t("Terracota", "Terracotta"), Accent.GREEN to t("Verde", "Green"), Accent.BLUE to t("Azul", "Blue"),
    Accent.PURPLE to t("Morado", "Purple"), Accent.PINK to t("Rosa", "Pink"), Accent.RED to t("Rojo", "Red"), Accent.ORANGE to t("Naranja", "Orange"),
    Accent.GREY to t("Gris", "Grey"),
)

internal fun nameOf(accent: Accent) = named().firstOrNull { it.first == accent }?.second ?: t("Otro color", "Another colour")

/**
 * The same colour in another hue, with the same light. What was readable stays just as readable,
 * because contrast only depends on the light of both colours.
 */
internal fun Color.turnedTo(accent: Accent): Color {
    if (accent == Accent.TERRACOTTA) return this
    val high = max(red, max(green, blue))
    val low = min(red, min(green, blue))
    if (high == low) return this
    val saturation = if (accent.hue == null) 0f else ((high - low) / (1 - abs(high + low - 1))).coerceIn(0f, 1f)
    val hue = (accent.hue ?: 0).toFloat()
    val light = luminance()
    var from = 0f
    var to = 1f
    repeat(16) {
        val middle = (from + to) / 2
        if (Color.hsl(hue, saturation, middle).luminance() < light) from = middle else to = middle
    }
    return Color.hsl(hue, saturation, (from + to) / 2, alpha)
}

/** As [turnedTo], but as far from [accent] as this colour is from terracotta, so that several that go together still do. */
internal fun Color.besideOf(accent: Accent): Color {
    val high = max(red, max(green, blue))
    val range = high - min(red, min(green, blue))
    if (accent.hue == null || accent == Accent.TERRACOTTA || range == 0f) return turnedTo(accent)
    val own = 60 * when (high) {
        red -> (green - blue) / range
        green -> (blue - red) / range + 2
        else -> (red - green) / range + 4
    }
    val hue = (own.roundToInt() - Accent.TERRACOTTA.hue!! + accent.hue).mod(360)
    // Only terracotta itself is left as it is written.
    return turnedTo(Accent(hue))
}

internal fun ColorScheme.turnedTo(accent: Accent): ColorScheme {
    if (accent == Accent.TERRACOTTA) return this
    fun Color.turned() = turnedTo(accent)
    return copy(
        primary = primary.turned(), onPrimary = onPrimary.turned(),
        primaryContainer = primaryContainer.turned(), onPrimaryContainer = onPrimaryContainer.turned(),
        secondary = secondary.turned(), onSecondary = onSecondary.turned(),
        secondaryContainer = secondaryContainer.turned(), onSecondaryContainer = onSecondaryContainer.turned(),
        background = background.turned(), onBackground = onBackground.turned(),
        surface = surface.turned(), onSurface = onSurface.turned(), onSurfaceVariant = onSurfaceVariant.turned(), surfaceTint = surfaceTint.turned(),
        surfaceContainer = surfaceContainer.turned(), surfaceContainerLow = surfaceContainerLow.turned(),
        surfaceContainerHigh = surfaceContainerHigh.turned(), surfaceContainerHighest = surfaceContainerHighest.turned(),
        outline = outline.turned(), outlineVariant = outlineVariant.turned(),
        inverseSurface = inverseSurface.turned(), inverseOnSurface = inverseOnSurface.turned(), inversePrimary = inversePrimary.turned(),
    )
}

/** A few colours by name, and any other with the bar. */
@Composable
internal fun AccentChoice(store: AppStore) {
    val base = WidgetAccent.APP.let { if (store.look.isDark()) it.dark!! else it.light!! }
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((accent, name) in named()) {
            FilterChip(
                accent == store.accent, { store.changeAccent(accent) }, { Text(name) },
                leadingIcon = { Box(Modifier.size(16.dp).background(base.turnedTo(accent), CircleShape)) },
            )
        }
    }
    Hint(t("Otro tono", "Another shade"))
    val wheel = remember(base) { Brush.horizontalGradient((0..359 step 20).map { base.turnedTo(Accent(it)) }) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(14.dp).background(wheel, CircleShape))
        val none = Color.Transparent
        Slider(
            (store.accent.hue ?: Accent.TERRACOTTA.hue!!).toFloat(),
            // While it moves it is only shown.
            { store.changeAccent(Accent(it.roundToInt()), isFinal = false) },
            Modifier.semantics { contentDescription = t("Tono del color de la app", "Shade of the colour of the app") },
            valueRange = 0f..359f,
            onValueChangeFinished = { store.changeAccent(store.accent) },
            colors = SliderDefaults.colors(activeTrackColor = none, inactiveTrackColor = none, activeTickColor = none, inactiveTickColor = none),
        )
    }
}
