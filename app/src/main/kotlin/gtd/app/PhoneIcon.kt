// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import android.content.pm.PackageManager.ComponentEnabledSetting
import android.content.pm.PackageManager.DONT_KILL_APP
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import gtd.ui.AppIcon
import gtd.ui.IconControl

/**
 * The picture on the home screen. Android takes it from what opens the app, so there is one entry in the
 * manifest for each, and choosing turns on one and turns off the others. Android itself remembers it, also after
 * an update, so it is not kept anywhere else and each phone has its own.
 */
class PhoneIcon(private val context: Context) : IconControl {
    override var chosen by mutableStateOf(read())
        private set

    private fun nameOf(icon: AppIcon) = ComponentName(
        context,
        when (icon) {
            AppIcon.CONSTELLATION -> "gtd.app.MainActivity"
            AppIcon.NIGHT -> "gtd.app.NightIcon"
            AppIcon.GLASS -> "gtd.app.GlassIcon"
        },
    )

    /** Without anything chosen, Android says the state by default, which is that of the first. */
    private fun read() = AppIcon.entries.firstOrNull {
        context.packageManager.getComponentEnabledSetting(nameOf(it)) == COMPONENT_ENABLED_STATE_ENABLED
    } ?: AppIcon.CONSTELLATION

    override fun choose(new: AppIcon) {
        val manager = context.packageManager
        fun stateOf(icon: AppIcon) = if (icon == new) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DISABLED
        // Without DONT_KILL_APP, Android would stop all of it. With it, it only leaves the screen if the entry turned off opened it.
        if (SDK_INT >= TIRAMISU) {
            manager.setComponentEnabledSettings(AppIcon.entries.map { ComponentEnabledSetting(nameOf(it), stateOf(it), DONT_KILL_APP) })
        } else {
            // The new one first, so that there is always one to open the app with.
            for (icon in AppIcon.entries.sortedBy { it != new }) manager.setComponentEnabledSetting(nameOf(icon), stateOf(icon), DONT_KILL_APP)
        }
        chosen = read()
    }

    /** Of the 108 parts of each side, the home screen shows the 72 in the middle. */
    @Composable
    override fun Picture(icon: AppIcon, modifier: Modifier) {
        val (back, front) = when (icon) {
            AppIcon.CONSTELLATION -> R.drawable.ic_constellation_back to R.drawable.ic_constellation
            AppIcon.NIGHT -> R.drawable.ic_night_back to R.drawable.ic_night
            AppIcon.GLASS -> R.drawable.ic_glass_back to R.drawable.ic_glass
        }
        Box(modifier) { for (layer in listOf(back, front)) Image(painterResource(layer), null, Modifier.fillMaxSize().scale(1.5f)) }
    }
}
