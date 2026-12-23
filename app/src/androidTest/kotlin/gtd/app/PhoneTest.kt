// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Intent
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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
            compose.onNodeWithText("Done today").performClick()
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
        Espresso.closeSoftKeyboard()
        Espresso.pressBack()
        compose.onNodeWithContentDescription("Capture").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Meditate").assertExists()
        Unit
    }
}
