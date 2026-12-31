// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Application
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class AppScreenTest {
    class Screen : AppScreen()

    @Test fun theChosenSizeReachesTheScreenAndItsDialogs() {
        val phone = RuntimeEnvironment.getApplication()
        val usual = phone.resources.configuration.densityDpi
        val zoom = AppZoom(phone)
        for (percent in listOf(100, 150, 70)) {
            zoom.choose(percent)
            Robolectric.buildActivity(Screen::class.java).use {
                var screen = 0f
                var dialog = 0f
                it.setup().get().setContent {
                    screen = LocalDensity.current.density
                    AlertDialog({}, confirmButton = { dialog = LocalDensity.current.density })
                }
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(usual * percent / 100, it.get().resources.configuration.densityDpi)
                assertEquals(usual * percent / 100 / 160f, screen, 0.01f)
                assertEquals(screen, dialog, 0f)
                it.get().follow(percent)
                assertTrue(!it.get().isChangingConfigurations)
            }
        }
    }
}
