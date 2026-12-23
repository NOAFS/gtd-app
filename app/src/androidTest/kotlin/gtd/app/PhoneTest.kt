// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import gtd.core.log.Kinds
import gtd.ui.AppStore
import gtd.ui.Language
import gtd.ui.Appointment
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaLocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** The main flows on a phone, with the real database. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as GtdApplication
    private lateinit var store: AppStore

    @Before fun start() {
        store = app.await().store
        store.finishStart()
        store.save(
            Action("meditate", "Meditate", store.today, Importance.ESSENTIAL, mapOf(store.today to Routine(Cadence.Every(1, Period.DAY, store.today)))),
        )
    }

    @After fun clean() = Kinds.all.forEach { kind -> store.data.all(kind).values.forEach { store.delete(it) } }

    private fun open(intent: Intent = Intent(context, MainActivity::class.java)) =
        ActivityScenario.launch<MainActivity>(intent).also { compose.runOnIdle { Language.isSpanish = false } }

    @Test fun completeSurvivesReopening() {
        open().use {
            compose.onNodeWithText("Meditate").assertIsOff().performClick()
            it.recreate()
            compose.runOnIdle { Language.isSpanish = false }
            compose.onNodeWithText("Meditate").assertIsOn()
        }
    }

    @Test fun captureAndClarify() = open().use {
        compose.onNodeWithContentDescription("Capture").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Try it")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Inbox", substring = true).performClick()
        compose.onNodeWithText("Throw away").performClick()
        compose.runOnIdle { assertTrue(store.data.captures.isEmpty()) }
    }

    @Test fun sharingFromAnotherAppOpensCapture() = open(
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Shared"),
    ).use {
        compose.onNodeWithText("Shared").assertExists()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals("Shared", store.data.captures.values.single().text) }
    }

    @Test fun backGoesOneStepUp() = open().use {
        compose.onNodeWithText("Areas").performClick()
        compose.onNodeWithContentDescription("Capture").performClick()
        // As anywhere in Android, if the keyboard is open the first one only closes it.
        Espresso.pressBack()
        if (compose.onAllNodesWithContentDescription("Capture").fetchSemanticsNodes().isEmpty()) Espresso.pressBack()
        compose.onNodeWithContentDescription("Capture").assertExists()
        compose.onNodeWithText("New area").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Meditate").assertExists()
        Unit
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
            val found = runBlocking { AndroidCalendar(context).appointments(store.today) }.sortedBy { it.name }
            assertEquals(listOf(Appointment("Birthday", null, null), Appointment("Dentist", LocalTime(10, 0), LocalTime(11, 0))), found)
        } finally {
            shell("content delete --uri $calendars/$id")
        }
    }
}
