// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import gtd.ui.ZoomControl

/** How big everything is on this phone. It is apart from the data, because a screen needs it before anything else. */
class AppZoom(private val context: Context) : ZoomControl {
    override var percent by mutableIntStateOf(stored(context))
        private set

    override fun choose(new: Int) {
        preferences(context).edit().putInt(ZOOM, new).apply()
        percent = new
    }

    companion object {
        private const val ZOOM = "zoom"

        private fun preferences(context: Context) = context.getSharedPreferences(ZOOM, Context.MODE_PRIVATE)

        fun stored(context: Context): Int = ZoomControl.read("${preferences(context).getInt(ZOOM, ZoomControl.USUAL)}")
    }
}

/**
 * A screen in the language and the size chosen in the app. The size changes the density of the whole screen, and not
 * only that of what Compose draws, because each dialog and each menu asks Android for it again. A screen cannot change
 * it once it has begun, so it has to begin again.
 */
abstract class AppScreen : ComponentActivity() {
    private var zoom = ZoomControl.USUAL
    private var densityOfPhone = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        zoom = AppZoom.stored(base)
        densityOfPhone = base.applicationContext.resources.configuration.densityDpi
        // It can be done only once, so everything goes together.
        val language = AppLanguage.override(base)
        if (language == null && zoom == ZoomControl.USUAL) return
        applyOverrideConfiguration((language ?: Configuration()).apply { if (zoom != ZoomControl.USUAL) densityDpi = base.resources.configuration.densityDpi * zoom / 100 })
    }

    fun follow(new: Int) {
        if (new != zoom) recreate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The size of the screen has changed in the settings of Android, and here the one before is fixed.
        if (zoom != ZoomControl.USUAL && applicationContext.resources.configuration.densityDpi != densityOfPhone) recreate()
    }
}
