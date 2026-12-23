// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import kotlinx.datetime.LocalDateTime
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

private class MemoryStorage(var text: String? = null) : Storage {
    override fun read() = text
    override fun write(text: String) { this.text = text }
}

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val storage = MemoryStorage()

    // A Wednesday.
    private var time = LocalDateTime(2026, 3, 11, 9, 0)

    private fun phone(dark: Boolean = false, test: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(822f, 1782f), density = Density(2f)) {
            val store = AppStore(storage, { time }, ::sampleData)
            setContent {
                var capturing by remember { mutableStateOf(false) }
                AppTheme(dark) { App(store, capturing, { capturing = it }) }
            }
            test()
        }

    private fun ComposeUiTest.shot(name: String) {
        val bitmap = onAllNodes(isRoot()).onFirst().captureToImage().asSkiaBitmap()
        val png = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!
        File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(png.bytes)
    }

    @Test fun oneTouchCompletesAndAnotherUndoes() = phone {
        shot("today")
        onNodeWithText("Meditar").assertIsOff().performClick()
        onNodeWithText("Meditar").assertIsOn()
        onNodeWithText("Meditar, hecho").assertExists()
        shot("today-done")
        onNodeWithText("Meditar").performClick()
        onNodeWithText("Meditar").assertIsOff()
    }

    @Test fun theSnackbarUndoes() = phone {
        onNodeWithText("Meditar").performClick()
        onNodeWithText("Deshacer").performClick()
        onNodeWithText("Meditar").assertIsOff()
    }

    @Test fun whatIsDoneSurvivesClosingTheApp() {
        phone { onNodeWithText("Meditar").performClick() }
        phone { onNodeWithText("Meditar").assertIsOn() }
        time = LocalDateTime(2026, 3, 12, 3, 0)
        phone { onNodeWithText("Meditar").assertIsOn() }
        time = LocalDateTime(2026, 3, 12, 5, 0)
        phone { onNodeWithText("Meditar").assertIsOff() }
    }

    @Test fun holdingPostpones() = phone {
        onNodeWithText("Pagar el recibo del agua").performTouchInput { longClick() }
        waitForIdle()
        shot("options")
        onNodeWithText("Mañana").performClick()
        waitForIdle()
        onNodeWithText("Pagar el recibo del agua").assertDoesNotExist()
    }

    @Test fun minimumDayLeavesOnlyTheEssential() = phone {
        onNodeWithText("Importante").performClick()
        shot("today-open")
        onNodeWithContentDescription("Más opciones").performClick()
        onNodeWithText("Día mínimo").performClick()
        onNodeWithText("Importante").assertDoesNotExist()
        onNodeWithText("Meditar").assertExists()
    }

    @Test fun capturingAndClarifying() = phone {
        onNodeWithContentDescription("Capturar").performClick()
        onNode(hasText("¿Qué tienes en la cabeza?")).performTextInput("Llamar al dentista")
        shot("capture")
        onNodeWithText("Guardar").performClick()
        onNodeWithText("Bandeja").performClick()
        shot("inbox")
        repeat(2) { onNodeWithText("Tirar").performClick() }
        onNodeWithText("Una acción").performClick()
        onNodeWithText("La bandeja está vacía").assertExists()
        onAllNodesWithText("Siguientes").onFirst().performClick()
        onNodeWithText("Llamar al dentista").assertExists()
        shot("next")
    }

    @Test fun leavingCaptureKeepsTheText() = phone {
        onNodeWithContentDescription("Capturar").performClick()
        onNode(hasText("¿Qué tienes en la cabeza?")).performTextInput("A medias")
        onNodeWithContentDescription("Cerrar").performClick()
        onNodeWithContentDescription("Capturar").performClick()
        onNodeWithText("A medias").assertExists()
    }

    @Test fun anEarlierDayCanBeCorrected() = phone(dark = true) {
        shot("today-dark")
        onNodeWithContentDescription("Día anterior").performClick()
        onNodeWithText("Meditar").performClick()
        onNodeWithText("Volver a hoy").performClick()
        onNodeWithText("Meditar").assertIsOff()
        assertEquals(1, Regex("\"DONE\"").findAll(storage.text!!).count())
    }
}
