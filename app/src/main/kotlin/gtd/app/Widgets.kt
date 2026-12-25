// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import gtd.ui.PhoneColors
import gtd.ui.WidgetControl
import gtd.ui.WidgetHeld
import gtd.ui.WidgetLook
import kotlinx.serialization.json.Json
import java.util.WeakHashMap

/** How each widget looks. It is of this phone, so it is not synchronised. */
class Widgets(private val context: Context, private val onChange: () -> Unit) : WidgetControl {
    private val kept = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    private var saved by mutableStateOf(kept.all.entries.mapNotNull { (id, look) -> read(look)?.let { id.toInt() to it } }.toMap())
    private var placed by mutableStateOf(emptyList<Int>())

    override var phoneColors by mutableStateOf(PhoneColors())
        private set

    override val looks: Map<Int, WidgetLook> get() = placed.associateWith(::of)

    fun of(id: Int): WidgetLook = saved[id] ?: WidgetLook()

    private fun read(look: Any?): WidgetLook? = (look as? String)?.let { runCatching { json.decodeFromString<WidgetLook>(it) }.getOrNull() }

    /** What only the system knows. Not for the main thread. */
    fun refresh() {
        placed = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TodayWidgetReceiver::class.java)).toList()
        // Some systems do not have wallpapers.
        val picture = runCatching { WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        phoneColors = PhoneColors(
            wallpaper = picture?.primaryColor?.toArgb()?.let { Color(it) },
            isLight = if (SDK_INT >= S) picture?.let { it.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0 } else null,
            lightAccent = system(android.R.color.system_accent1_600),
            darkAccent = system(android.R.color.system_accent1_200),
            lightBackground = system(android.R.color.system_accent1_50),
            darkBackground = system(android.R.color.system_accent2_900),
        )
    }

    private fun system(color: Int): Color? = if (SDK_INT >= S) Color(context.getColor(color)) else null

    override fun change(id: Int, look: WidgetLook) {
        saved = saved + (id to look)
        kept.edit().putString("$id", json.encodeToString(look)).apply()
        onChange()
    }

    fun forget(ids: IntArray) {
        saved = saved - ids.toSet()
        placed = placed - ids.toSet()
        kept.edit().apply { ids.forEach { remove("$it") } }.apply()
    }

    /** What was completed in a widget a moment ago, and is still seen where it was. */
    var held by mutableStateOf(emptyList<WidgetHeld>())
        private set
    private val since = WeakHashMap<WidgetHeld, Long>()

    /** Whether [line] has just been completed, so that another touch can only be the same one twice. */
    @Synchronized
    fun isJustHeld(line: WidgetHeld) = SystemClock.elapsedRealtime() - (since[line] ?: 0) < DOUBLE_TOUCH

    @Synchronized
    fun hold(line: WidgetHeld) {
        since[line] = SystemClock.elapsedRealtime()
        held = held + line
        onChange()
    }

    /** Lets [line] go where it belongs. */
    @Synchronized
    fun release(line: WidgetHeld) {
        if (line !in held) return
        held = held - line
        onChange()
    }

    private companion object {
        const val DOUBLE_TOUCH = 500L
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
