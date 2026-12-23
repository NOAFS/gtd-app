// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Intent
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The main flows on a phone. Each test leaves things as it found them. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun open(intent: Intent = Intent(context, MainActivity::class.java)) = ActivityScenario.launch<MainActivity>(intent)

    @Test fun completeSurvivesReopening() {
        open().use {
            compose.onNodeWithText("Meditar").assertIsOff().performClick()
            compose.onNodeWithText("Meditar").assertIsOn()
            it.recreate()
            compose.onNodeWithText("Meditar").assertIsOn()
        }
        open().use {
            compose.onNodeWithText("Meditar").assertIsOn().performClick()
            compose.onNodeWithText("Meditar").assertIsOff()
        }
    }

    @Test fun captureAndClarify() = open().use {
        compose.onNodeWithContentDescription("Capturar").performClick()
        compose.onNode(hasText("¿Qué tienes en la cabeza?")).performTextInput("Prueba")
        compose.onNodeWithText("Guardar").performClick()
        compose.onNodeWithText("Bandeja").performClick()
        repeat(3) { compose.onNodeWithText("Tirar").performClick() }
        compose.onNodeWithText("La bandeja está vacía").assertExists()
    }

    @Test fun sharingFromAnotherAppOpensCapture() = open(
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Compartido"),
    ).use {
        compose.onNodeWithText("Compartido").assertExists()
        compose.onNodeWithContentDescription("Cerrar").performClick()
        Unit
    }
}
