// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.Direction
import gtd.core.IfMissed
import gtd.core.Importance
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val folder = Files.createTempDirectory("gtd").toFile()

    // A Wednesday.
    private var time = LocalDateTime(2026, 3, 11, 9, 0)
    private val start = LocalDate(2026, 3, 2)
    private var millis = 1_000L
    private var db = Database(BundledSQLiteDriver(), File(folder, "db").path) { millis++ }
    private lateinit var store: AppStore

    @BeforeTest fun spanish() { Language.isSpanish = true }
    @AfterTest fun clean() {
        db.close()
        folder.deleteRecursively()
    }

    private fun daily(name: String, importance: Importance, change: Action.() -> Action = { this }) = Action(
        name, name, start, importance,
        routine = mapOf(start to Routine(Cadence.Every(1, Period.DAY, start), ifMissed = IfMissed.EXPIRES)),
    ).change()

    private fun sample() = db.write {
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
        put(daily("Leer", Importance.IMPORTANT) { copy(quantity = 20.0, unit = "páginas") })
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
        put(Plan(Plan.idOf(Period.WEEK, start), mapOf("o" to Outcome("Dejar el baño decidido"))))
    }

    private fun phone(dark: Boolean = false, fontScale: Float = 1f, platform: Platform = Platform.None, test: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(822f, 1782f), density = Density(2f, fontScale)) {
            store = AppStore(db) { time }
            val nav = Navigator()
            setContent { AppTheme(dark) { App(store, nav, platform) } }
            test()
        }

    private fun reopen() {
        db.close()
        db = Database(BundledSQLiteDriver(), File(folder, "db").path) { millis++ }
    }

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val bitmap = onAllNodes(isRoot()).onLast().captureToImage().asSkiaBitmap()
        val png = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!
        File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(png.bytes)
    }

    private fun ComposeUiTest.touch(text: String) = onNodeWithText(text).performClick()
    private fun ComposeUiTest.touchIcon(name: String) = onNodeWithContentDescription(name).performClick()
    private fun ComposeUiTest.hold(text: String) {
        onNodeWithText(text).performTouchInput { longClick() }
        waitForIdle()
    }
    private fun ComposeUiTest.write(hint: String, text: String) {
        onNode(hasText(hint) and hasSetTextAction()).performScrollTo().performTextInput(text)
        onNode(hasText(text) and hasSetTextAction()).performImeAction()
    }

    @Test fun oneTouchCompletesAndAnotherUndoes() {
        sample()
        phone {
            shot("today")
            onNodeWithText("Meditar").assertIsOff().performClick()
            onNodeWithText("Meditar").assertIsOn()
            onNodeWithText("Meditar, hecho").assertExists()
            touch("Meditar")
            onNodeWithText("Meditar").assertIsOff()
            touch("Meditar")
        }
        reopen()
        phone { onNodeWithText("Meditar").assertIsOn() }
        time = LocalDateTime(2026, 3, 12, 3, 0)
        phone { onNodeWithText("Meditar").assertIsOn() }
        time = LocalDateTime(2026, 3, 12, 5, 0)
        phone { onNodeWithText("Meditar").assertIsOff() }
    }

    @Test fun theSnackbarUndoes() {
        sample()
        phone {
            touch("Meditar")
            touch("Deshacer")
            onNodeWithText("Meditar").assertIsOff()
        }
    }

    @Test fun holdingPostponesOrChanges() {
        sample()
        phone {
            hold("Pagar el recibo del agua")
            shot("options")
            touch("Mañana")
            waitForIdle()
            onNodeWithText("Pagar el recibo del agua").assertDoesNotExist()
            hold("Ejercicio de fuerza · piernas")
            touch("Hacer «brazos»")
            waitForIdle()
            onNodeWithText("Ejercicio de fuerza · brazos").assertIsOn()
        }
    }

    @Test fun anActionWithStepsOpensThem() {
        sample()
        phone {
            touch("Importante")
            shot("today-open")
            touch("Preparar la maleta")
            onNodeWithText("Ropa").performScrollTo().performClick()
            onNodeWithText("Ropa").assertIsOn()
            shot("action")
        }
        assertTrue(db.snapshot.actions.getValue("Maleta").steps.getValue("1").done)
    }

    @Test fun minimumDayLeavesOnlyTheEssential() {
        sample()
        phone {
            onNodeWithText("Importante").assertExists()
            touchIcon("Más opciones")
            touch("Día mínimo")
            onNodeWithText("Importante").assertDoesNotExist()
            onNodeWithText("Meditar").assertExists()
        }
    }

    @Test fun capturingAndClarifying() {
        sample()
        phone {
            touchIcon("Capturar")
            onNode(hasSetTextAction()).performTextInput("Llamar al dentista")
            shot("capture")
            touch("Guardar")
            touch("Siguientes")
            shot("next")
            touch("Bandeja")
            shot("inbox")
            touch("Una acción")
            touch("Varias acciones")
            onNode(hasSetTextAction()).performTextInput("Buscar una receta")
            touch("Aceptar")
            waitForIdle()
            shot("project-new")
            onNodeWithText("Buscar una receta").assertExists()
        }
        assertEquals(listOf("Llamar al dentista"), db.snapshot.captures.values.map { it.text })
        assertTrue(db.snapshot.actions.values.any { it.name == "Comprar un filtro para la cafetera" })
        val bread = db.snapshot.projects.values.single { it.name == "Aprender a hacer pan" }
        assertEquals("Buscar una receta", db.snapshot.actions.values.single { it.place == bread.id }.name)
    }

    @Test fun leavingCaptureKeepsTheText() {
        sample()
        phone {
            touchIcon("Capturar")
            onNode(hasSetTextAction()).performTextInput("A medias")
            touchIcon("Volver")
        }
        reopen()
        phone {
            touchIcon("Capturar")
            onNodeWithText("A medias").assertExists()
        }
    }

    @Test fun anEarlierDayCanBeCorrected() {
        sample()
        phone(dark = true) {
            shot("today-dark")
            touchIcon("Día anterior")
            touch("Meditar")
            touch("Volver a hoy")
            onNodeWithText("Meditar").assertIsOff()
        }
        assertEquals(LocalDate(2026, 3, 10), db.snapshot.records.of("Meditar").single().day)
    }

    @Test fun creatingARoutine() {
        sample()
        phone {
            touch("Siguientes")
            hold("Pedir cita en la peluquería")
            touch("Ver detalle")
            waitForIdle()
            touch("Una sola vez")
            touch("Días de la semana")
            touch("vie")
            touch("Caduca")
            shot("routine")
            onNodeWithText("Guardar").performScrollTo().performClick()
        }
        val routine = db.snapshot.actions.getValue("Cita").routine.values.single()
        assertEquals(setOf(3, 5), (routine.cadence as Cadence.Weekdays).days.map { it.ordinal + 1 }.toSet())
        assertEquals(IfMissed.EXPIRES, routine.ifMissed)
    }

    @Test fun areasAndProjects() {
        sample()
        phone {
            touch("Áreas")
            shot("areas")
            touch("Reformar el baño")
            shot("project")
            write("Añadir una acción", "Elegir los azulejos")
            onNodeWithText("Elegir los azulejos").assertExists()
            touchIcon("Más opciones")
            touch("Borrar")
            waitForIdle()
            onNodeWithText("Reformar el baño").assertDoesNotExist()
            touch("Deshacer")
            onNodeWithText("Reformar el baño").assertExists()
        }
        assertEquals(3, db.snapshot.actions.values.count { it.place == "bano" })
    }

    @Test fun editingTextSavesItself() {
        sample()
        phone {
            touch("Áreas")
            touch("Hogar")
            shot("area")
            onNode(hasText("Hacia dónde quieres que vaya")).performTextInput("Una casa tranquila")
            touchIcon("Volver")
            onNodeWithText("Una casa tranquila").assertExists()
        }
    }

    @Test fun theWholeReview() {
        sample()
        time = LocalDateTime(2026, 3, 8, 19, 0)
        phone {
            touch("Revisión")
            shot("review")
            touch("Empezar la revisión")
            touch("No ha salido")
            touch("Dependía de otros")
            shot("review-1")
            touch("Siguiente")
            repeat(2) { touch("Tirar") }
            touch("Siguiente")
            onNodeWithText("Proyectos parados").assertExists()
            write("Siguiente acción", "Mirar billetes")
            onNodeWithText("Organizar el viaje").assertDoesNotExist()
            touch("Siguiente")
            onNodeWithText("A la espera").assertExists()
            shot("review-4")
            touch("Siguiente")
            onNodeWithText("Áreas sin movimiento").assertExists()
            touch("Siguiente")
            onNodeWithText("Hábitos que no salen").assertExists()
            touch("Siguiente")
            touch("Repetir: Dejar el baño decidido")
            write("Qué quieres haber conseguido", "Billetes comprados")
            shot("review-7")
            touch("Terminar")
            waitForIdle()
            onNodeWithText("La revisión de esta semana está hecha.").assertExists()
            onNodeWithText("Billetes comprados").assertExists()
        }
        assertEquals(2, db.snapshot.plans.getValue("week-2026-03-09").outcomes.size)
    }

    @Test fun startingFromNothing() = phone {
        shot("start")
        touch("Empezar")
        onNodeWithText("Todavía no hay nada").assertExists()
        touch("Áreas")
        onNodeWithText("Hogar").assertExists()
        assertEquals(4, db.snapshot.areas.size)
    }

    @Test fun searchingAndTheTrash() {
        sample()
        phone {
            touch("Áreas")
            touchIcon("Buscar")
            onNode(hasSetTextAction()).performTextInput("jardin")
            onNodeWithText("Jardín").performClick()
            touchIcon("Más opciones")
            touch("Borrar")
            waitForIdle()
            touchIcon("Volver")
            touchIcon("Más opciones")
            touch("Papelera")
            shot("trash")
            touch("Área: Jardín")
            assertEquals("Jardín", db.snapshot.areas.getValue("jardin").name)
        }
    }

    @Test fun settingsAndLimits() {
        sample()
        phone {
            touchIcon("Más opciones")
            touch("Ajustes")
            shot("settings")
            onNodeWithText("Miércoles").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("30")
            touch("Aceptar")
            waitForIdle()
        }
        assertEquals(mapOf(3 to 30), db.snapshot.settings.minutesPerDay)
        phone {
            touch("Siguientes")
            hold("Pedir cita en la peluquería")
            touch("Ver detalle")
            waitForIdle()
            touch("Una sola vez")
            onNodeWithText("Con esta, el miércoles suma 1 h. Tu límite es 30 min.").assertExists()
        }
    }

    @Test fun importFromTodoist() {
        val todoist = object : Platform.Bare() {
            override suspend fun fetch(url: String, token: String) = when {
                token != "good" -> throw FetchException(401)
                "projects" in url -> """{"results":[{"id":"h","name":"Hogar"}]}"""
                else -> """{"results":[
                    {"id":"1","content":"Meditar","project_id":"h","labels":["B1-Esencial","F1-Diaria"],"due":{"date":"2026-03-10","string":"every day","is_recurring":true}},
                    {"id":"2","content":"Pintar la valla","project_id":"h","labels":["jardin"]}]}"""
            }
        }
        phone(platform = todoist) {
            touch("Vengo de Todoist")
            onNode(hasSetTextAction()).performTextInput("bad")
            touch("Leer mis tareas")
            onNodeWithText("Todoist no acepta este token").assertExists()
            onNode(hasSetTextAction()).performTextReplacement("good")
            touch("Leer mis tareas")
            shot("import")
            onNodeWithText("Importar").performScrollTo().performClick()
            onNodeWithText("Meditar").assertExists()
            assertEquals(setOf("jardin"), store.data.tags.values.map { it.name }.toSet())
            assertEquals(setOf("Meditar", "Pintar la valla"), store.data.actions.values.map { it.name }.toSet())
            assertEquals(4, store.imported.size)
            runOnIdle { store.undoImport() }
            assertTrue(store.data.actions.isEmpty() && store.data.areas.isEmpty() && store.imported.isEmpty())
        }
    }

    @Test fun englishAndLargeText() {
        sample()
        Language.isSpanish = false
        phone(fontScale = 1.8f) {
            shot("today-large")
            onNodeWithText("Essential").assertExists()
            touch("Next")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Pedir cita en la peluquería"))
            hold("Pedir cita en la peluquería")
            onNodeWithText("See details").performScrollTo().performClick()
            waitForIdle()
            shot("action-large")
        }
    }

    @Test fun theExportHasEverything() {
        sample()
        val text = exportText(db.snapshot)
        for (word in listOf("Meditar", "Jardín", "Fontanería", "Dejar el baño decidido")) assertTrue(word in text, word)
        assertNull(Regex("\"value\"").find(text))
    }
}
