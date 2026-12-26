// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFFA84A32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF7DDD3),
    onPrimaryContainer = Color(0xFF4A1B0D),
    secondary = Color(0xFFA84A32),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7DDD3),
    onSecondaryContainer = Color(0xFF4A1B0D),
    background = Color(0xFFFBF8F6),
    onBackground = Color(0xFF251A16),
    surface = Color(0xFFFBF8F6),
    onSurface = Color(0xFF251A16),
    onSurfaceVariant = Color(0xFF6B5A54),
    surfaceContainer = Color(0xFFF4EEEA),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEEE6E1),
    surfaceContainerHighest = Color(0xFFE6DCD6),
    outline = Color(0xFF8A7770),
    outlineVariant = Color(0xFFE3D9D4),
    inverseSurface = Color(0xFF382E2A),
    inverseOnSurface = Color(0xFFF6EFEB),
    inversePrimary = Color(0xFFF2B09A),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF2B09A),
    onPrimary = Color(0xFF4E1C0D),
    primaryContainer = Color(0xFF693120),
    onPrimaryContainer = Color(0xFFFBDDD2),
    secondary = Color(0xFFF2B09A),
    onSecondary = Color(0xFF4E1C0D),
    secondaryContainer = Color(0xFF693120),
    onSecondaryContainer = Color(0xFFFBDDD2),
    background = Color(0xFF181210),
    onBackground = Color(0xFFECE2DD),
    surface = Color(0xFF181210),
    onSurface = Color(0xFFECE2DD),
    onSurfaceVariant = Color(0xFFB9A8A1),
    surfaceContainer = Color(0xFF221B18),
    surfaceContainerLow = Color(0xFF221B18),
    surfaceContainerHigh = Color(0xFF2C2421),
    surfaceContainerHighest = Color(0xFF382F2B),
    outline = Color(0xFF998780),
    outlineVariant = Color(0xFF3B312D),
    inverseSurface = Color(0xFFECE2DD),
    inverseOnSurface = Color(0xFF382E2A),
    inversePrimary = Color(0xFFA84A32),
)

/** For screens that switch off the black dots. */
private val Black = Dark.copy(
    background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF120D0B), surfaceContainerLow = Color(0xFF120D0B),
)

/** For electronic ink: no greys that it would draw with dots, and lines instead of soft backgrounds. */
private val Ink = lightColorScheme(
    primary = Color.Black, onPrimary = Color.White, primaryContainer = Color.Black, onPrimaryContainer = Color.White,
    secondary = Color.Black, onSecondary = Color.White, secondaryContainer = Color(0xFFD0D0D0), onSecondaryContainer = Color.Black,
    background = Color.White, onBackground = Color.Black, surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color.White, onSurfaceVariant = Color(0xFF303030), surfaceTint = Color.White,
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerLowest = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFD0D0D0),
    outline = Color.Black, outlineVariant = Color.Black, error = Color.Black, onError = Color.White,
    inverseSurface = Color.Black, inverseOnSurface = Color.White, inversePrimary = Color.White,
)

enum class Look { SYSTEM, LIGHT, DARK, BLACK, INK }

@Composable
fun Look.isDark() = when (this) {
    Look.SYSTEM -> isSystemInDarkTheme()
    Look.LIGHT, Look.INK -> false
    else -> true
}

internal fun colorsOf(look: Look, isDark: Boolean, accent: Accent): ColorScheme = when {
    look == Look.INK -> Ink
    look == Look.BLACK -> Black.turnedTo(accent)
    isDark -> Dark.turnedTo(accent)
    else -> Light.turnedTo(accent)
}

@Composable
fun AppTheme(look: Look = Look.SYSTEM, accent: Accent = Accent.TERRACOTTA, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = look.isDark().let { isDark -> remember(look, isDark, accent) { colorsOf(look, isDark, accent) } },
) {
    // The wave of a touch leaves marks on electronic ink.
    if (look == Look.INK) CompositionLocalProvider(LocalRippleConfiguration provides null, content = content) else content()
}
