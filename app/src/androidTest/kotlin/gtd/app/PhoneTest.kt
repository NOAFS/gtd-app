// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import java.io.File
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Bitmap
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gtd.core.Action
import gtd.core.Cadence
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Routine
import gtd.core.Tag
import gtd.core.log.Kinds
import gtd.core.measureOf
import gtd.core.withMeasure
import gtd.ui.AppStore
import gtd.ui.Language
import gtd.ui.LanguageChoice
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.Sync
import gtd.sync.android.KeystoreSecrets
import gtd.ui.Appointment
import gtd.ui.WidgetAccent
import gtd.ui.WidgetBackground
import gtd.ui.WidgetLook
import gtd.ui.WidgetNote
import gtd.ui.WidgetShadow
import gtd.ui.WidgetShadowColor
import gtd.ui.touchWidgetRow
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** The main flows on a phone, with the real database. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as GtdApplication
    private lateinit var store: AppStore

    // What was done stays in the records even if the action is deleted, so each test has its own.
    private val meditate = Database.newId()

    @Before fun start() {
        store = app.await().store
        store.finishStart()
        store.save(
            Action(meditate, "Meditate", store.today, Importance.ESSENTIAL, mapOf(store.today to Routine(Cadence.Every(1, Period.DAY, store.today)))),
        )
    }

    @After fun clean() = Kinds.all.forEach { kind -> store.data.all(kind).values.forEach { store.delete(it) } }

    private fun open(intent: Intent = Intent(context, AppActivity::class.java)) =
        ActivityScenario.launch<AppActivity>(intent).also { compose.runOnIdle { Language.isSpanish = false } }

    @Test fun completeSurvivesReopening() {
        open().use {
            compose.onNodeWithText("Meditate").assertIsOff().performClick()
            it.recreate()
            compose.runOnIdle { Language.isSpanish = false }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithText("Meditate").assertIsOn()
        }
    }

    @Test fun whatWasNotMarkedYesterdayIsAskedOnce() {
        val yesterday = LocalDate.fromEpochDays(store.today.toEpochDays() - 1)
        val water = Database.newId()
        store.save(Action(water, "Water the plants", yesterday, routine = mapOf(yesterday to Routine(Cadence.Every(1, Period.DAY, yesterday)))))
        store.save(store.data.settings.copy(asksUnmarked = true, askedUntil = null))
        open().use {
            compose.onNodeWithText("Did you do any of this?").assertExists()
            compose.onNodeWithText("Water the plants").assertIsOff().performClick()
            compose.onNodeWithText("Water the plants").assertIsOn()
            Espresso.pressBack()
            compose.onNodeWithText("Did you do any of this?").assertDoesNotExist()
            compose.runOnIdle { assertEquals(yesterday, store.data.records.of(water).single().day) }
        }
        open().use { compose.onNodeWithText("Did you do any of this?").assertDoesNotExist() }
    }

    @Test fun captureAndClarify() = open().use {
        compose.onNodeWithContentDescription("Capture").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Try it")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Inbox", substring = true).performClick()
        compose.onNodeWithText("Try it").performClick()
        compose.onNodeWithText("Throw away").performClick()
        compose.runOnIdle { assertTrue(store.data.captures.isEmpty()) }
    }

    @Test fun sharingFromAnotherAppOpensCapture() = open(
        Intent(context, AppActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Shared"),
    ).use {
        compose.onNodeWithText("Shared").assertExists()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals("Shared", store.data.captures.values.single().text) }
    }

    @Test fun theTabsAreAboveTheBarOfTheSystem() = open().use {
        var bottom = 0
        it.onActivity { activity ->
            val root = activity.window.decorView
            bottom = root.height - ViewCompat.getRootWindowInsets(root)!!.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        val label = compose.onNodeWithText("Next", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        assertTrue("$label, and the bar starts at $bottom", label.height > 0 && label.bottom <= bottom)
        Unit
    }

    @Test fun linksOpenThings() {
        open(Intent(Intent.ACTION_VIEW, Uri.parse("urdimbre://action/$meditate"), context, AppActivity::class.java)).use {
            compose.onNodeWithText("Repeats").assertExists()
        }
        open(Intent(Intent.ACTION_VIEW, Uri.parse("urdimbre://capture?text=Two%20words"), context, AppActivity::class.java)).use {
            compose.onNodeWithText("Two words").assertExists()
            compose.onNodeWithText("Save").performClick()
        }
        open(Intent(Intent.ACTION_VIEW, Uri.parse("urdimbre://goal/none"), context, AppActivity::class.java)).use {
            compose.onNodeWithText("Meditate").assertExists()
        }
    }

    @Test fun backGoesOneStepUp() = open().use {
        compose.onNodeWithText("Review").performClick()
        compose.onNodeWithContentDescription("Capture").performClick()
        // As anywhere in Android, if the keyboard is open the first one only closes it.
        Espresso.pressBack()
        if (compose.onAllNodesWithContentDescription("Capture").fetchSemanticsNodes().isEmpty()) Espresso.pressBack()
        compose.onNodeWithContentDescription("Capture").assertExists()
        compose.onNodeWithText("Meditate").assertDoesNotExist()
        // The menu closes before leaving the tab.
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Search").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Search").assertDoesNotExist()
        compose.onNodeWithText("Meditate").assertDoesNotExist()
        Espresso.pressBack()
        compose.onNodeWithText("Meditate").assertExists()
        // From an earlier day, to the present one and not out of the app.
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithText("Back to today").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Back to today").assertDoesNotExist()
        Unit
    }

    /** Only that the system accepts it: what the list of recent apps shows cannot be read from here. */
    @Test fun itCanBeHiddenInTheRecentApps() = open().use {
        for (on in listOf(true, false)) {
            onMain { store.hideInRecents(on) }
            compose.onNodeWithText("Meditate").assertExists()
        }
    }

    @Test fun severalActionsMoveTogether() = open().use {
        val names = listOf("Sweep", "Mop")
        val tag = Database.newId()
        val actions = names.map { name -> store.newAction(name).copy(tags = mapOf(tag to true)) }
        onMain { store.save(Tag(tag, "t_home"), *actions.toTypedArray()) }
        fun places() = compose.runOnIdle { actions.map { store.data.actions.getValue(it.id).place } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Areas").performClick()
        compose.onNodeWithText("No place").performClick()
        compose.onNodeWithText("Move several at once").performClick()
        compose.onNodeWithText("#t_home (2)").performClick()
        // What is chosen stays when the phone turns.
        it.recreate()
        compose.runOnIdle { Language.isSpanish = false }
        compose.onNodeWithText("Move 2").performClick()
        compose.onNodeWithText("In a new area").performClick()
        compose.onNodeWithText("OK").performClick()
        val area = compose.runOnIdle { store.data.areas.values.single { it.name == "Home" }.id }
        assertEquals(listOf(area, area), places())
        compose.onNodeWithText("Undo").performClick()
        assertEquals(listOf(null, null), places())
        compose.runOnIdle { assertTrue(store.data.areas.isEmpty()) }
    }

    @Test fun theSizeCanBeChosen() = open().use {
        val usual = context.resources.configuration.densityDpi
        fun density(): Int {
            var density = 0
            it.onActivity { activity -> density = activity.resources.configuration.densityDpi }
            return density
        }
        /** That of the button of a dialog, which Android draws apart from the screen. */
        fun dialog(): Int {
            compose.onNodeWithText("Planning").performClick()
            compose.onAllNodesWithText("Essential").onFirst().performScrollTo().performClick()
            compose.waitForIdle()
            val height = compose.onNodeWithText("OK").fetchSemanticsNode().size.height
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            return height
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        val before = dialog()
        try {
            for (percent in listOf(150, 70)) {
                compose.onNodeWithText("Look and language (Idioma)").performClick()
                compose.onNodeWithText("$percent%").performScrollTo().performClick()
                // The screen only goes on while the test waits for it.
                compose.waitUntil(20_000) { density() == usual * percent / 100 }
                compose.runOnIdle { Language.isSpanish = false }
                // The same screen is still there.
                compose.onNodeWithText("$percent%").assertExists()
                compose.onNodeWithContentDescription("Back").performClick()
                assertEquals(before * percent / 100f, dialog().toFloat(), 4f)
            }
            it.recreate()
            assertEquals(usual * 70 / 100, density())
        } finally {
            onMain { app.zoom.choose(100) }
        }
        compose.waitUntil(20_000) { density() == usual }
    }

    @Test fun theLanguageCanBeChosen() = open().use {
        fun shows(text: String) = compose.waitUntil(20_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        fun languageOfAndroid(): String {
            var language = ""
            it.onActivity { activity -> language = activity.resources.configuration.locales[0].language }
            return language
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Look and language (Idioma)").performClick()
        try {
            compose.onNodeWithText("Español").performScrollTo().performClick()
            shows("Aspecto e idioma (Language)")
            waitFor(20) { languageOfAndroid() == "es" }
            it.recreate()
            shows("Aspecto e idioma (Language)")
            assertEquals(LanguageChoice.SPANISH, app.language.chosen)
        } finally {
            onMain { app.language.choose(LanguageChoice.SYSTEM) }
        }
        shows("Look and language (Idioma)")
        waitFor(20) { languageOfAndroid() == "en" }
    }

    @Test fun theLicencesComeWithTheApp() {
        for (file in listOf("gpl-3.0", "apache-2.0", "others")) assertTrue(file, app.await().platform.license(file).length > 1000)
    }

    /** What is noted is asked for over whatever there is, and nothing is done until it is answered. */
    @Test fun aReminderAsksForWhatIsNoted() {
        if (Build.VERSION.SDK_INT >= 33) shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        store.remindHere(true)
        val at = LocalDateTime.now().plusSeconds(80).truncatedTo(ChronoUnit.MINUTES)
        store.save(store.data.actions.getValue(meditate).withMeasure("energy", measureOf("Energy", 0.0)).copy(time = LocalTime(at.hour, at.minute)))
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun shown() = notifications.activeNotifications.firstOrNull { it.tag == meditate }
        fun done() = store.data.agenda.today(store.today).done.singleOrNull { it.action.id == meditate }
        waitFor(110) { shown() != null }
        open().use {
            // Android lets the system open it from the notification. Here it is the app that does.
            val options = if (Build.VERSION.SDK_INT < 34) null else ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
            fun touchIt() {
                assertTrue("touching it already asks", shown()!!.notification.actions == null)
                shown()!!.notification.contentIntent.send(context, 0, null, null, null, null, options)
                // While one screen goes and the other comes there may be none, and looking for something in it fails.
                waitFor(20) { runCatching { compose.onAllNodesWithContentDescription("Energy: 4").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            }
            touchIt()
            compose.onNodeWithText("Cancel").performClick()
            compose.waitForIdle()
            assertTrue(done() == null && shown() != null)
            Thread.sleep(1_000)
            touchIt()
            compose.onNodeWithContentDescription("Energy: 4").performClick()
            // Behind it, Today has a group with the same name.
            compose.onNode(hasText("Done") and hasAnyAncestor(isDialog())).performClick()
            waitFor(10) { done() != null && shown() == null }
            assertEquals(mapOf("energy" to 4.0), done()!!.measures)
        }
        store.remindHere(false)
    }

    @Test fun remindsAtItsTimeAndIsDoneFromThere() {
        if (Build.VERSION.SDK_INT >= 33) shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        store.remindHere(true)
        // At least twenty seconds ahead, on a whole minute.
        val at = LocalDateTime.now().plusSeconds(80).truncatedTo(ChronoUnit.MINUTES)
        val again = at.plusMinutes(1)
        store.save(store.data.actions.getValue(meditate).at(LocalTime(at.hour, at.minute)).alsoAt(null, LocalTime(again.hour, again.minute)))
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun shown() = notifications.activeNotifications.firstOrNull { it.tag == meditate }
        assertEquals(null, shown())
        waitFor(110) { shown() != null }
        val late = Duration.between(at, LocalDateTime.now()).seconds
        assertTrue("It came $late s after its time", late in 0..20)
        assertTrue(shown()!!.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("Time: "))
        // As if the person put it aside: the other reminder comes all the same.
        notifications.cancel(meditate, shown()!!.id)
        waitFor(5) { shown() == null }
        waitFor(90) { shown() != null }
        assertTrue(LocalDateTime.now() >= again)
        shown()!!.notification.actions.single().actionIntent.send()
        waitFor(10) { store.data.agenda.today(store.today).done.any { it.action.id == meditate } && shown() == null }
        store.remindHere(false)
    }

    private fun waitFor(seconds: Int, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            assertTrue("It did not happen in $seconds s", System.nanoTime() < end)
            Thread.sleep(500)
        }
    }

    @Test fun theWidgetShowsToday() {
        shell("appwidget grantbind --package ${context.packageName} --user 0")
        val host = AppWidgetHost(context, 1)
        val manager = AppWidgetManager.getInstance(context)
        val id = host.allocateAppWidgetId()
        try {
            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, TodayWidgetReceiver::class.java)))
            lateinit var view: View
            onMain {
                host.startListening()
                view = host.createView(context, id, manager.getAppWidgetInfo(id))
            }
            fun waitFor(text: String) {
                var shown = emptyList<String>()
                repeat(60) {
                    onMain {
                        val side = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
                        view.measure(side, side)
                        view.layout(0, 0, 1000, 1000)
                        shown = textsIn(view)
                    }
                    if (text in shown) return
                    Thread.sleep(500)
                }
                throw AssertionError("\"$text\" is not in the widget, but $shown")
            }
            // What is seen before placing it, and what is opened when it is placed.
            val info = manager.getAppWidgetInfo(id)
            assertEquals(ComponentName(context, WidgetActivity::class.java), info.configure)
            assertEquals(R.drawable.widget_preview, info.previewImage)
            if (Build.VERSION.SDK_INT >= 31) {
                assertEquals(R.layout.widget_preview, info.previewLayout)
                assertEquals(0, info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)
            }
            waitFor("Today · 1")
            waitFor("Essential · 1")
            store.touchWidgetRow(meditate, wasDone = false)
            waitFor("Today")
            // What is done is there, in a closed group.
            waitFor("Done · 1")
            onMain { assertFalse("Meditate" in textsIn(view)) }
            val widgets = (context.applicationContext as GtdApplication).widgets
            widgets.change(id, WidgetLook(opacity = 30, background = WidgetBackground.WALLPAPER, accent = WidgetAccent.WALLPAPER, isTight = true, note = WidgetNote.BESIDE, closed = emptySet()))
            waitFor("Meditate")
            for (color in WidgetShadowColor.entries) widgets.change(id, widgets.of(id).copy(shadow = WidgetShadow.STRONG, shadowColor = color))
            waitFor("Meditate")
            keepPicture(view)
        } finally {
            onMain(host::stopListening)
            host.deleteAppWidgetId(id)
        }
    }

    /** Once, a phone closed the app here with a failure outside Kotlin. The folder is of memory; the rest is the real thing. */
    @Test fun connectingManyTimesWhileWriting() {
        class Memory : RemoteFolder {
            val files = ConcurrentHashMap<String, ByteArray>()
            override val serverTime: Long? = null
            override fun list(path: String): List<RemoteFile>? {
                val inside = if (path.isEmpty()) "" else "$path/"
                return files.keys.filter { it.startsWith(inside) }.map { it.removePrefix(inside) }.groupBy { it.substringBefore('/') }
                    .map { (name, all) -> RemoteFile(name, all.any { '/' in it }, files[inside + name]?.size?.toLong() ?: 0, null) }
            }
            override fun get(path: String) = files[path]
            override fun create(path: String, bytes: ByteArray) = files.putIfAbsent(path, bytes) == null
            override fun delete(path: String) { files.keys.removeAll { it == path || it.startsWith("$path/") } }
            override fun makeFolder(path: String) = Unit
            override fun deleteIfEmpty() = Unit
        }
        val isOn = AtomicBoolean(true)
        open().use {
            val writing = thread {
                var n = 0
                while (isOn.get()) {
                    store.save(store.data.actions.getValue(meditate).copy(name = "Meditate ${n++}"))
                    Thread.sleep(20)
                }
            }
            try {
                repeat(10) {
                    val folder = Memory()
                    val sync = Sync(store.db, KeystoreSecrets(context, "test"), open = { folder })
                    val account = Account("https://example.org", "ana", "x", "Urdimbre")
                    assertEquals(null, sync.create(account, "four words of a password").problem)
                    sync.disconnect()
                    assertEquals(null, sync.join(account, "four words of a password").problem)
                    sync.disconnect()
                }
            } finally {
                isOn.set(false)
                writing.join()
            }
        }
    }

    /** For a person to look at it afterwards. */
    private fun keepPicture(view: View) {
        val picture = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)
        onMain { Canvas(picture).apply { drawColor(Color.rgb(40, 80, 130)) }.let(view::draw) }
        val file = File(context.getExternalFilesDir(null), "widget.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("cp $file /sdcard/Download/widget.png")
    }

    private fun onMain(work: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(work)

    private fun textsIn(view: View): List<String> = when (view) {
        is TextView -> listOf("${view.text}")
        is ViewGroup -> (0 until view.childCount).flatMap { textsIn(view.getChildAt(it)) }
        else -> emptyList()
    }

    /** Runs as the shell, which may write in the calendar. */
    private fun shell(command: String): String =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
            .let(ParcelFileDescriptor::AutoCloseInputStream).use { it.readBytes().decodeToString() }

    @Test fun readsTheAppointmentsOfTheDay() {
        val calendars = "content://com.android.calendar/calendars"
        val sync = "caller_is_syncadapter=true&account_name=test&account_type=LOCAL"
        shell(
            "content insert --uri $calendars?$sync --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:test " +
                "--bind calendar_displayName:s:test --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1",
        )
        val id = Regex("_id=(\\d+)").findAll(shell("content query --uri $calendars --projection _id")).last().groupValues[1]
        try {
            val zone = ZoneId.systemDefault()
            val day = store.today.toJavaLocalDate()
            fun insert(name: String, from: Long, to: Long, more: String) = shell(
                "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$id --bind title:s:$name " +
                    "--bind dtstart:l:$from --bind dtend:l:$to $more",
            )
            val ten = day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            insert("Dentist", ten, ten + 3_600_000, "--bind eventTimezone:s:${zone.id}")
            val midnight = day.toEpochDay() * 86_400_000
            insert("Birthday", midnight, midnight + 86_400_000, "--bind eventTimezone:s:UTC --bind allDay:i:1")
            insert("Tomorrow", midnight + 86_400_000, midnight + 2 * 86_400_000, "--bind eventTimezone:s:UTC --bind allDay:i:1")
            shell("pm grant ${context.packageName} android.permission.READ_CALENDAR")
            val calendar = AndroidCalendar(context)
            fun appointments(without: Set<String>) = runBlocking { calendar.appointments(store.today, without) }.sortedBy { it.name }
            assertEquals(listOf("test"), runBlocking { calendar.calendars() }.filter { it.id == id }.map { it.name })
            assertEquals(emptyList<Appointment>(), appointments(without = setOf(id)))
            val found = appointments(without = emptySet())
            assertEquals(listOf(Appointment("Birthday", null, null, "test"), Appointment("Dentist", LocalTime(10, 0), LocalTime(11, 0), "test")), found)
            // The calendar asks for many days at once.
            val tomorrow = store.today.plus(1, DateTimeUnit.DAY)
            val several = runBlocking { calendar.appointments(store.today, tomorrow.plus(40, DateTimeUnit.DAY), emptySet()) }
            assertEquals(mapOf(store.today to found.toSet(), tomorrow to setOf(Appointment("Tomorrow", null, null, "test"))), several.mapValues { it.value.toSet() })
            open().use {
                compose.onNodeWithText("Calendar").performClick()
                compose.onNodeWithText("Appointments").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("Dentist").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("10:00 – 11:00 · test").assertExists()
            }
        } finally {
            shell("content delete --uri $calendars/$id")
        }
    }
}
