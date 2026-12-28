// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import gtd.ui.PhoneColors
import gtd.ui.WidgetGroup
import gtd.ui.WidgetLook
import gtd.ui.WidgetNote
import gtd.ui.WidgetRow
import gtd.ui.WidgetShadow
import gtd.ui.WidgetShadowColor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.lang.reflect.Modifier

/**
 * The widget as Android draws it, without a phone: what is asked of the home screen can only be seen
 * once it is drawn. It leaves the pictures in build/widget. What moves does not move here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [33], qualifiers = "w400dp-h800dp-xhdpi")
class WidgetDrawingTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val host = AppWidgetHostView(activity).apply { setAppWidget(1, null) }
    private val screen = FrameLayout(activity).apply {
        setBackgroundColor(0xFFE0A060.toInt())
        addView(host, WIDTH, HEIGHT)
        activity.setContentView(this)
    }
    private val looks = mapOf("transparent" to WidgetLook(opacity = 0, isTight = true), "solid" to WidgetLook())

    @Test fun onlyWhatIsCompletedChanges() = looks.forEach { (name, look) ->
        show(look, done = null)
        val before = draw("$name-before")
        show(look, done = "Read")
        assertEquals(name, listOf("Read"), changed(before, draw("$name-done")))
        // And completely, circle and letters.
        val line = line("Read")
        assertTrue(name, all<CheckBox>(line).single().isChecked)
        show(look, done = null)
        assertEquals(name, emptyList<String>(), changed(before, draw("$name-back")))
    }

    @Test fun theHomeScreenFillsOnlyTheCircleThatIsTouched() = looks.forEach { (name, look) ->
        show(look, done = null)
        val before = draw("$name-before")
        all<CheckBox>(line("Read")).single().run {
            isChecked = true
            jumpDrawablesToCurrentState()
        }
        assertEquals(name, listOf("Read"), changed(before, draw("$name-touched")))
    }

    @Test fun theNoteIsSeenBelowTheTitle() = looks.forEach { (name, look) ->
        show(look, done = null)
        draw("$name-before")
        val note = all<TextView>(line("Read")).single { it.text.toString() == "30 min" }
        assertTrue(name, note.isShown && note.height > 0)
    }

    @Test fun whatIsSaidOfEachLineCanGoBesideItsNameOrBeLeftOut() = looks.forEach { (name, usual) ->
        val long = "Prepare what is needed for the trip of the whole family"
        val rows = listOf(
            row("Read").copy(duration = "30 min"),
            row("Study").copy(note = "17:00", duration = "5 min"),
            row(long).copy(note = "17:00 · since yesterday · last day · 1 of 3 times", duration = "2 h"),
            row("Wash"),
        )
        fun heights(note: WidgetNote, isTight: Boolean): List<Int> {
            show(usual.copy(note = note, isTight = isTight), listOf(WidgetGroup("ROUTINES", "Routines", rows)))
            draw("$name-note-$note-$isTight")
            return rows.map { line(it.title).height }
        }
        fun notes(task: String) = all<TextView>(line(task)).filter { it !is CheckBox && it.isShown && it.text.toString() != task }.map { it.text.toString() }.filter { it.isNotEmpty() }
        for (isTight in listOf(false, true)) {
            val below = heights(WidgetNote.BELOW, isTight)
            assertEquals(name, listOf("17:00 · 5 min"), notes("Study"))
            val beside = heights(WidgetNote.BESIDE, isTight)
            assertEquals(name, listOf("17:00 · 5 min"), notes("Study"))
            assertTrue("$name $below $beside", beside.distinct().size == 1 && beside.first() < below.first())
            // However long the note is, most of the line is for the name.
            assertTrue(name, all<TextView>(line(long)).single { it.text.toString() == long }.width > WIDTH / 2 - 40)
            assertEquals(name, beside, heights(WidgetNote.BESIDE_WITHOUT_DURATION, isTight))
            assertEquals(name, listOf("17:00"), notes("Study"))
            assertEquals(name, emptyList<String>(), notes("Read"))
            assertEquals(name, beside, heights(WidgetNote.NONE, isTight))
            assertEquals(name, emptyList<String>(), notes("Study"))
        }
    }

    @Test fun whatIsPausedBeginsClosedAndCanBeOpened() = looks.forEach { (name, look) ->
        val groups = listOf(WidgetGroup(WidgetGroup.PAUSED, "Paused", listOf(row("Swim"))), WidgetGroup(WidgetGroup.DONE, "Done", listOf(row("Walk"))))
        fun texts(look: WidgetLook): List<String> {
            show(look, groups)
            draw("$name-paused-${look.isPausedOpen}")
            return all<TextView>(all<ListView>(host).single()).filter { it.isShown && it !is CheckBox }.map { it.text.toString() }.filter { it.isNotEmpty() }
        }
        // Also without titles for the rest, and what is paused is not counted as left.
        for (one in listOf(look, look.copy(groups = false))) {
            assertEquals(name, listOf("Paused · 1", "Done · 1"), texts(one))
            assertEquals(name, listOf("Paused · 1", "Swim", "Done · 1"), texts(one.folding(WidgetGroup.PAUSED)))
            assertTrue(name, all<TextView>(host).none { it.text.toString() == "Today · 1" })
        }
    }

    @Test fun whatIsPausedHasItsTitlesInside() = looks.forEach { (name, look) ->
        val rows = listOf(row("Swim").copy(part = "Essential"), row("Study").copy(part = "Important", note = "30 min"), row("Read").copy(part = "Important", isDone = true))
        val groups = listOf(WidgetGroup(WidgetGroup.PAUSED, "Paused", rows), WidgetGroup(WidgetGroup.DONE, "Done", listOf(row("Walk"))))
        fun texts(look: WidgetLook): List<String> {
            show(look.folding(WidgetGroup.PAUSED), groups)
            draw("$name-parts-${look.groups}")
            return all<TextView>(all<ListView>(host).single()).filter { it.isShown && it !is CheckBox }.map { it.text.toString() }.filter { it.isNotEmpty() }
        }
        assertEquals(name, listOf("Paused · 2", "Essential · 1", "Swim", "Important · 1", "Study", "30 min", "Read", "Done · 1"), texts(look))
        // Who does not want titles in the widget does not have them here either.
        assertEquals(name, listOf("Paused · 2", "Swim", "Study", "30 min", "Read", "Done · 1"), texts(look.copy(groups = false)))
    }

    /** The home screen would fill it when touched, and it would stay so when the questions are left without answering. */
    @Test fun whatAsksHasTheSameCircleButTheHomeScreenDoesNotFillIt() = looks.forEach { (name, look) ->
        fun show(asks: Boolean, isDone: Boolean) = show(look, listOf(WidgetGroup("ROUTINES", "Routines", TASKS.map { if (it == "Read") row(it).copy(asks = asks, isDone = isDone) else row(it) })))
        for (isDone in listOf(false, true)) {
            show(asks = false, isDone)
            val before = draw("$name-asks-not-$isDone")
            show(asks = true, isDone)
            assertEquals("$name $isDone", emptyList<String>(), changed(before, draw("$name-asks-$isDone")))
            assertTrue(name, all<CheckBox>(line("Read")).isEmpty())
        }
    }

    /** How strong it is and its colour come from a style, so each one of the screen needs its own. */
    @Test fun theShadowIsTheOneThatWasChosen() {
        for (color in WidgetShadowColor.entries - WidgetShadowColor.AUTO) for (shade in listOf(color.light, color.dark)) assertTrue("$color", shade in TodayWidget.SHADOW_COLORS)
        fun picture(shadow: WidgetShadow, color: WidgetShadowColor = WidgetShadowColor.AUTO, opacity: Int = 0): List<Int> {
            show(WidgetLook(opacity = opacity, shadow = shadow, shadowColor = color), done = "Read")
            val picture = draw("shadow-$opacity-$shadow-$color")
            return (0 until HEIGHT).flatMap { y -> (0 until WIDTH).map { x -> picture.getPixel(x, y) } }
        }
        for (opacity in listOf(0, 100)) {
            val pictures = WidgetShadow.entries.drop(1).map { picture(it, opacity = opacity) } +
                (WidgetShadowColor.entries - WidgetShadowColor.AUTO).map { picture(WidgetShadow.STRONG, it, opacity) }
            // Black is what the automatic colour gives to white letters.
            assertEquals("$opacity", pictures.size - 1, pictures.distinct().size)
        }
        assertEquals(picture(WidgetShadow.AUTO), picture(WidgetShadow.MEDIUM))
        assertEquals(picture(WidgetShadow.AUTO, opacity = 100), picture(WidgetShadow.NONE, opacity = 100))
    }

    /** What is seen when choosing the widget. The pictures, for home screens that do not draw the example, are copied from here. */
    @Test fun theExampleCanBeDrawnByTheHomeScreen() = example("en")

    @Test @Config(qualifiers = "es-w400dp-h800dp-xhdpi") fun theExampleInSpanish() = example("es")

    @Test @Config(qualifiers = "w400dp-h800dp-night-xhdpi") fun theExampleWhenThePhoneIsDark() = example("night")

    private fun example(name: String) {
        val view = RemoteViews(activity.packageName, R.layout.widget_preview).apply(activity, FrameLayout(activity))
        val width = 600
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, width, view.measuredHeight)
        val picture = Bitmap.createBitmap(width, view.measuredHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        File("build/widget/example-$name.png").apply { parentFile?.mkdirs() }.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(all<TextView>(view).all { it.text.isNotEmpty() && it.height > 0 })
    }

    private fun row(name: String) = WidgetRow(name, name, null, isDone = false, needsApp = false)

    private fun show(look: WidgetLook, done: String?) {
        val rows = TASKS.map { WidgetRow(it, it, if (it == "Read") "30 min" else null, isDone = it == done, needsApp = false) }
        show(look, listOf(WidgetGroup("ROUTINES", "Routines", rows)))
    }

    private fun show(look: WidgetLook, groups: List<WidgetGroup>) {
        val views = runBlocking {
            object : GlanceAppWidget() {
                override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
                    TodayWidget().Content(context, look, Palette(look, PhoneColors(isLight = false), isDark = true), groups)
                }
            }.compose(activity, size = DpSize((WIDTH / 2).dp, (HEIGHT / 2).dp))
        }
        host.updateAppWidget(views)
        fill(all<ListView>(host).single(), checkNotNull(items(views)))
    }

    /** The names of the lines that are not the same in both pictures. */
    private fun changed(before: Bitmap, now: Bitmap): List<String> = TASKS.filter { task ->
        val line = line(task)
        val top = all<ListView>(host).single().top + line.top
        (top until top + line.height).any { y -> (0 until WIDTH).any { x -> before.getPixel(x, y) != now.getPixel(x, y) } }
    }

    private fun line(task: String): View = all<ListView>(host).single().let { list ->
        (0 until list.childCount).map(list::getChildAt).single { line -> all<TextView>(line).any { it.text.toString() == task } }
    }

    private inline fun <reified T : View> all(view: View): List<T> = inside(view).filterIsInstance<T>()

    private fun inside(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { inside(view.getChildAt(it)) } else emptyList()

    private fun draw(name: String): Bitmap {
        screen.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY))
        screen.layout(0, 0, WIDTH, HEIGHT)
        val picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(picture))
        val file = File("build/widget/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return picture
    }

    /** Only the system may fill the list, so it is done here as it does, using again the lines that there are. */
    private fun fill(list: ListView, items: RemoteViews.RemoteCollectionItems) {
        val adapter = list.adapter as? Lines ?: Lines(items).also { list.adapter = it }
        adapter.items = items
        adapter.notifyDataSetChanged()
    }

    private class Lines(var items: RemoteViews.RemoteCollectionItems) : BaseAdapter() {
        override fun getCount() = items.itemCount
        override fun getItem(position: Int) = position
        override fun getItemId(position: Int) = items.getItemId(position)
        override fun hasStableIds() = true
        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val views = items.getItemView(position)
            // Those of a title and of a line are not the same.
            if (old != null && runCatching { views.reapply(parent.context, old) }.isSuccess) return old
            return views.apply(parent.context, parent)
        }
    }

    private fun items(views: RemoteViews): RemoteViews.RemoteCollectionItems? {
        val parts = fields(views).filterIsInstance<List<*>>().flatten().filterNotNull()
        return parts.firstNotNullOfOrNull { part -> fields(part).firstNotNullOfOrNull { it as? RemoteViews.RemoteCollectionItems } }
            ?: parts.firstNotNullOfOrNull { part -> (listOf(part) + fields(part)).filterIsInstance<RemoteViews>().firstNotNullOfOrNull(::items) }
    }

    private fun fields(of: Any): List<Any> = generateSequence<Class<*>>(of.javaClass) { it.superclass }.flatMap { it.declaredFields.asSequence() }
        .filter { !Modifier.isStatic(it.modifiers) }.mapNotNull { it.isAccessible = true; it.get(of) }.toList()

    private companion object {
        const val WIDTH = 760
        const val HEIGHT = 700
        val TASKS = listOf("Study", "Read", "Languages", "Be bored for 30 minutes", "Wash")
    }
}
