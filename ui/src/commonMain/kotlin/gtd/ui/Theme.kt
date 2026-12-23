// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1D6B5B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E9E2),
    onPrimaryContainer = Color(0xFF0B3A30),
    secondary = Color(0xFF1D6B5B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E9E2),
    onSecondaryContainer = Color(0xFF0B3A30),
    background = Color(0xFFF7F9F8),
    onBackground = Color(0xFF17211E),
    surface = Color(0xFFF7F9F8),
    onSurface = Color(0xFF17211E),
    onSurfaceVariant = Color(0xFF56635F),
    surfaceContainer = Color(0xFFEDF1EF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE6EBE9),
    surfaceContainerHighest = Color(0xFFDCE3E0),
    outline = Color(0xFF74827D),
    outlineVariant = Color(0xFFD5DDDA),
    inverseSurface = Color(0xFF25302C),
    inverseOnSurface = Color(0xFFEDF2F0),
    inversePrimary = Color(0xFF86CDB9),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF86CDB9),
    onPrimary = Color(0xFF07352B),
    primaryContainer = Color(0xFF1F4A40),
    onPrimaryContainer = Color(0xFFD0EEE4),
    secondary = Color(0xFF86CDB9),
    onSecondary = Color(0xFF07352B),
    secondaryContainer = Color(0xFF1F4A40),
    onSecondaryContainer = Color(0xFFD0EEE4),
    background = Color(0xFF111614),
    onBackground = Color(0xFFE2E8E5),
    surface = Color(0xFF111614),
    onSurface = Color(0xFFE2E8E5),
    onSurfaceVariant = Color(0xFFA3B0AB),
    surfaceContainer = Color(0xFF1A211E),
    surfaceContainerLow = Color(0xFF1A211E),
    surfaceContainerHigh = Color(0xFF232B28),
    surfaceContainerHighest = Color(0xFF2E3834),
    outline = Color(0xFF83918C),
    outlineVariant = Color(0xFF303A36),
    inverseSurface = Color(0xFFE2E8E5),
    inverseOnSurface = Color(0xFF25302C),
    inversePrimary = Color(0xFF1D6B5B),
)

/** For screens that switch off the black dots. */
private val Black = Dark.copy(
    background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF0D1210), surfaceContainerLow = Color(0xFF0D1210),
)

enum class Look { SYSTEM, LIGHT, DARK, BLACK }

@Composable
fun Look.isDark() = when (this) {
    Look.SYSTEM -> isSystemInDarkTheme()
    Look.LIGHT -> false
    else -> true
}

@Composable
fun AppTheme(look: Look = Look.SYSTEM, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (look == Look.BLACK) Black else if (look.isDark()) Dark else Light,
    content = content,
)
