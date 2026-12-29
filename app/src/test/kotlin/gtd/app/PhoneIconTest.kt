// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import gtd.ui.AppIcon
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30, 33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneIconTest {
    private val context = RuntimeEnvironment.getApplication()
    private val open = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)

    /** What the home screen would show to open the app. */
    private fun shown() = context.packageManager.queryIntentActivities(open, 0).map { it.activityInfo }

    @Test fun thereIsAlwaysOneAndOnlyOneIconToOpenTheApp() {
        assertEquals(AppIcon.CONSTELLATION, PhoneIcon(context).chosen)
        // The name that whoever comes from an earlier version has on the home screen.
        assertEquals(listOf("gtd.app.MainActivity"), shown().map { it.name })
        val pictures = mutableSetOf<Int>()
        for (icon in listOf(AppIcon.NIGHT, AppIcon.GLASS, AppIcon.CONSTELLATION)) {
            PhoneIcon(context).choose(icon)
            assertEquals("it is remembered", icon, PhoneIcon(context).chosen)
            val one = shown().single()
            assertEquals("gtd.app.AppActivity", one.targetActivity)
            pictures += one.iconResource
        }
        assertEquals(3, pictures.size)
    }

    @Test fun whatIsDrawnFitsInAnyShape() {
        val side = 432
        for ((name, id) in listOf("constellation" to R.mipmap.ic_launcher, "night" to R.mipmap.ic_launcher_night, "glass" to R.mipmap.ic_launcher_glass)) {
            val icon = context.getDrawable(id) as AdaptiveIconDrawable
            for ((part, layer) in listOf("front" to icon.foreground, "back" to icon.background)) {
                val drawn = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                layer.setBounds(0, 0, side, side)
                layer.draw(Canvas(drawn))
                File("build/icon").apply { mkdirs() }.resolve("$name-$part.png").outputStream().use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val far = (0 until side * side).filter { drawn.getPixel(it % side, it / side) ushr 24 > 128 }
                    .maxOf { hypot(it % side - side / 2.0, it / side - side / 2.0) } * 108 / side
                // Android promises to show what is up to 33 from the centre.
                if (part == "front") assertTrue("$name: $far", far in 30.0..33.5) else assertTrue("$name: $far", far > 75)
            }
        }
    }
}
