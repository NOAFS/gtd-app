// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.Direction
import gtd.core.Horizon
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Measure
import gtd.core.Outcome
import gtd.core.Period
import gtd.core.Plan
import gtd.core.Project
import gtd.core.Routine
import gtd.core.Status
import gtd.core.Step
import gtd.core.VariantRule
import gtd.core.Variants
import gtd.data.Database
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

@OptIn(ExperimentalTestApi::class)
abstract class PhoneTest {
    private val folder = Files.createTempDirectory("gtd").toFile()

    // A Wednesday.
    protected var time = LocalDateTime(2026, 3, 11, 9, 0)
    protected val start = LocalDate(2026, 3, 2)
    protected var millis = 1_000L
    protected var db = Database(BundledSQLiteDriver(), File(folder, "db").path) { millis++ }
    protected lateinit var store: AppStore
    protected lateinit var nav: Navigator

    @BeforeTest fun spanish() {
        Language.isSpanish = true
        // The tests would not wait for it.
        background = EmptyCoroutineContext
    }
    @AfterTest fun clean() {
        db.close()
        folder.deleteRecursively()
    }

    protected fun daily(name: String, importance: Importance, change: Action.() -> Action = { this }) = Action(
        name, name, start, importance,
        routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start), ifMissed = IfMissed.EXPIRES)),
    ).change()

    protected fun sample() = db.write {
        put(Area("salud", "Salud", direction = "Tener energía para lo que me gusta", order = 1.0))
        put(Area("casa", "Hogar", order = 2.0))
        put(Area("jardin", "Jardín", parent = "casa", order = 3.0))
        put(Project("bano", "Reformar el baño", start, "casa", note = "Esperando el presupuesto", noteDate = start))
        put(Project("viaje", "Organizar el viaje", start, order = 2.0))
        put(daily("Meditar", Importance.ESSENTIAL) { copy(minutes = 15, place = "salud") })
        put(
            daily("Ejercicio de fuerza", Importance.ESSENTIAL) {
                copy(minutes = 40, place = "salud", variants = Variants(listOf("piernas", "brazos"), VariantRule.InOrder))
            },
        )
        put(daily("Leer", Importance.IMPORTANT) { copy(measures = mapOf("p" to Measure("Páginas", isNumber = true, unit = "páginas", usual = 20.0, addsUp = true))) })
        put(daily("Caligrafía", Importance.IMPROVEMENT))
        put(
            daily("Bebidas azucaradas", Importance.IMPORTANT) {
                copy(routine = routine.mapValues { it.value.copy(direction = Direction.AVOID) })
            },
        )
        put(Action("Limpiar", "Limpiar el horno", start, routine = mapOf(start to Routine(Cadence.Quota(1, Period.WEEK)))))
        put(Action("Pagar", "Pagar el recibo del agua", start, Importance.ESSENTIAL, due = LocalDate(2026, 3, 10), minutes = 5))
        put(Action("Medidas", "Tomar medidas", start, place = "bano", minutes = 10))
        put(Action("Cita", "Pedir cita en la peluquería", start, minutes = 5))
        put(Action("Maleta", "Preparar la maleta", start, due = LocalDate(2026, 3, 11), steps = mapOf("1" to Step("Ropa"), "2" to Step("Cargador", 1.0))))
        put(Action("Presupuesto", "Presupuesto del fontanero", start, place = "bano", waitingFor = "Fontanería", status = mapOf(start to Status.WAITING)))
        put(Capture("c1", "Comprar un filtro para la cafetera", start, time = 1))
        put(Capture("c2", "Aprender a hacer pan", start, time = 2))
        put(Plan(Plan.idOf(Horizon.WEEK, start), mapOf("o" to Outcome("Dejar el baño decidido"))))
    }

    protected fun phone(dark: Boolean = false, look: Look = if (dark) Look.DARK else Look.LIGHT, fontScale: Float = 1f, platform: Platform = Platform.None, size: Size = Size(822f, 1782f), density: Float = 2f, test: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = size, density = Density(density, fontScale)) {
            store = AppStore(db) { time }
            nav = Navigator()
            setContent { AppTheme(look, store.accent) { App(store, nav, platform) } }
            test()
        }

    protected fun reopen() {
        db.close()
        db = Database(BundledSQLiteDriver(), File(folder, "db").path) { millis++ }
    }

    protected fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val bitmap = onAllNodes(isRoot()).onLast().captureToImage().asSkiaBitmap()
        val png = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!
        File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(png.bytes)
    }

    protected fun ComposeUiTest.touch(text: String) = onNodeWithText(text).performClick()
    /** Once the proposal has been on the screen for a moment. */
    protected fun ComposeUiTest.accept() {
        mainClock.advanceTimeBy(SEEN_MILLIS + 100)
        touch("Aceptar")
    }
    protected fun ComposeUiTest.touchIcon(name: String) = onNodeWithContentDescription(name).performClick()
    /** All of them, from the menu at the side. */
    protected fun ComposeUiTest.openAreas() {
        touchIcon("Más opciones")
        waitForIdle()
        touch("Áreas")
        waitForIdle()
    }
    protected fun ComposeUiTest.hold(text: String) {
        onNodeWithText(text).performTouchInput { longClick() }
        waitForIdle()
    }
    /** Drags by [dp] what is moved by the icon with this [name]. */
    protected fun ComposeUiTest.drag(name: String, dp: Float) {
        onNodeWithContentDescription(name).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, dp * density / 10)) }
            up()
        }
        waitForIdle()
    }
    protected fun ComposeUiTest.write(hint: String, text: String) {
        onNode(hasText(hint) and hasSetTextAction()).performScrollTo().performTextInput(text)
        onNode(hasText(text) and hasSetTextAction()).performImeAction()
    }

    /** What is done is in a closed group. */
    protected fun ComposeUiTest.openDone() = onNodeWithText("Hechas").performScrollTo().performClick()


    protected fun store0() = db.snapshot

    protected fun done(action: String, vararg days: Int) = days.forEach { d ->
        store.show(LocalDate(2026, 3, d))
        store.data.agenda.today(store.shownDay).pending.single { it.action.id == action }.let { store.complete(it) }
        store.show(store.today)
    }

    protected fun ui() = Ui(store, nav, Platform.None, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
}
