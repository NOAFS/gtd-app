// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.DayChoice
import gtd.core.DaySharing
import gtd.core.Direction
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Horizon
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Measure
import gtd.core.Milestone
import gtd.core.Outcome
import gtd.core.Period
import gtd.core.Plan
import gtd.core.Prize
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.Rest
import gtd.core.Routine
import gtd.core.Settings
import gtd.core.Status
import gtd.core.Step
import gtd.core.Tag
import gtd.core.VariantRule
import gtd.core.Variants
import gtd.core.taskByOrder
import gtd.core.log.Kinds
import gtd.data.Database
import gtd.sync.Problem
import gtd.sync.SyncException
import gtd.sync.SyncResult
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val folder = Files.createTempDirectory("gtd").toFile()

    // A Wednesday.
    private var time = LocalDateTime(2026, 3, 11, 9, 0)
    private val start = LocalDate(2026, 3, 2)
    private var millis = 1_000L
    private var db = Database(BundledSQLiteDriver(), File(folder, "db").path) { millis++ }
    private lateinit var store: AppStore
    private lateinit var nav: Navigator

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
        put(Plan(Plan.idOf(Horizon.WEEK, start), mapOf("o" to Outcome("Dejar el baño decidido"))))
    }

    private fun phone(dark: Boolean = false, look: Look = if (dark) Look.DARK else Look.LIGHT, fontScale: Float = 1f, platform: Platform = Platform.None, test: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(822f, 1782f), density = Density(2f, fontScale)) {
            store = AppStore(db) { time }
            nav = Navigator()
            setContent { AppTheme(look, store.accent) { App(store, nav, platform) } }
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
    /** Once the proposal has been on the screen for a moment. */
    private fun ComposeUiTest.accept() {
        mainClock.advanceTimeBy(SEEN_MILLIS + 100)
        touch("Aceptar")
    }
    private fun ComposeUiTest.touchIcon(name: String) = onNodeWithContentDescription(name).performClick()
    private fun ComposeUiTest.hold(text: String) {
        onNodeWithText(text).performTouchInput { longClick() }
        waitForIdle()
    }
    private fun ComposeUiTest.write(hint: String, text: String) {
        onNode(hasText(hint) and hasSetTextAction()).performScrollTo().performTextInput(text)
        onNode(hasText(text) and hasSetTextAction()).performImeAction()
    }

    /** What is done is in a closed group. */
    private fun ComposeUiTest.openDone() = onNodeWithText("Hechas").performScrollTo().performClick()

    @Test fun oneTouchCompletesAndAnotherUndoes() {
        sample()
        phone {
            shot("today")
            onNodeWithText("Meditar").assertIsOff().performClick()
            onNodeWithText("Meditar").assertDoesNotExist()
            openDone()
            onNodeWithText("Meditar").assertIsOn()
            onNodeWithText("Meditar, hecho").assertExists()
            touch("Meditar")
            onNodeWithText("Meditar").assertIsOff()
            touch("Meditar")
        }
        reopen()
        phone { onNodeWithText("Meditar").performScrollTo().assertIsOn() }
        time = LocalDateTime(2026, 3, 12, 3, 0)
        phone { onNodeWithText("Meditar").performScrollTo().assertIsOn() }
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
            openDone()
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

    @Test fun choosingTheTaskOfTheDayDoesNotCompleteIt() {
        sample()
        phone {
            touch("Elegir la tarea del día")
            shot("choose-task")
            touch("Pedir cita en la peluquería")
            onNodeWithText("Tarea del día").assertExists()
            onNodeWithText("Pedir cita en la peluquería").assertIsOff()
        }
    }

    @Test fun anOpenGroupStaysOpen() {
        sample()
        phone {
            onNodeWithText("Leer").assertDoesNotExist()
            touch("Importante")
            onNodeWithText("Leer").assertExists()
        }
        reopen()
        phone {
            onNodeWithText("Leer").assertExists()
            touch("Importante")
            onNodeWithText("Leer").assertDoesNotExist()
        }
    }

    @Test fun whatHasNoMarginLeftLeavesTheClosedGroup() {
        sample()
        db.write { put(Action("Sabanas", "Cambiar las sábanas", start, Importance.ESSENTIAL, routine = mapOf(start to Routine(Cadence.Quota(1, Period.WEEK))))) }
        phone { onNodeWithText("Cambiar las sábanas").assertDoesNotExist() }
        time = LocalDateTime(2026, 3, 15, 9, 0)
        phone {
            touch("Cambiar las sábanas")
            openDone()
            onNodeWithText("Cambiar las sábanas").assertIsOn()
        }
    }

    /** As it comes from Todoist, with the date of the end of the week. */
    @Test fun whatBeginsLaterThisWeekHasMargin() {
        val sunday = LocalDate(2026, 3, 15)
        db.write { put(Action("Peinar", "Peinar al gato", start, Importance.ESSENTIAL, routine = mapOf(sunday to Routine(Cadence.Every(1, Period.WEEK, sunday), Period.WEEK)))) }
        phone {
            onNodeWithText("Peinar al gato").assertDoesNotExist()
            touch("Con más margen")
            touch("Peinar al gato")
            openDone()
            onNodeWithText("Peinar al gato").assertIsOn()
            onNodeWithText("Esencial").assertDoesNotExist()
        }
    }

    @Test fun whatIsPlannedTheFirstDaysIsForThisWeek() = phone {
        touch("Empezar")
        touch("Revisión")
        onNodeWithText("La primera revisión toca el domingo, cuando haya una semana que mirar.").assertExists()
        shot("review-new")
        write("Qué quieres haber conseguido", "Trastero vacío")
        time = LocalDateTime(2026, 3, 15, 19, 0)
        store.refreshDay()
        touch("Empezar la revisión")
        onNodeWithText("Trastero vacío").assertExists()
    }

    @Test fun theLighterWeekStaysWhereItWasWhenTheRoutineChanges() {
        val rule = VariantRule.EveryWeeks(6, start)
        db.write { put(daily("Fuerza", Importance.ESSENTIAL) { copy(variants = Variants(listOf("piernas", "brazos", "descarga"), rule), routine = mapOf(start to Routine(Cadence.Weekdays(setOf(start.dayOfWeek))))) }) }
        phone {
            hold("Fuerza · piernas")
            touch("Ver detalle")
            touch("Repetición")
            onNodeWithText("Esa semana toca «descarga». Las demás semanas, las otras van por orden.").performScrollTo()
            shot("lighter-week")
            onNodeWithText("Guardar").performScrollTo().performClick()
            waitForIdle()
        }
        assertEquals(rule, db.snapshot.actions.getValue("Fuerza").variants!!.rule)
        assertEquals(2, db.snapshot.actions.getValue("Fuerza").routine.size)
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
            touch("Un proyecto, con varias acciones")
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
            // Another app shares something with the box open.
            runOnIdle { store.addToDraft("Compartido") }
            onNodeWithText("A medias\nCompartido").assertExists()
            touch("Guardar")
            touchIcon("Capturar")
            onNodeWithText("Compartido", substring = true).assertDoesNotExist()
        }
    }

    @Test fun whatIsSharedManyTimesDoesNotFillTheBox() {
        store = AppStore(db) { time }
        store.draft = "A medias"
        repeat(5) { store.addToDraft("x".repeat(60_000)) }
        assertTrue(store.draft.startsWith("A medias\nx"))
        assertTrue(store.draft.length <= 100_001)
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

    @Test fun whatWasAvoidedCanBeTakenBackLater() {
        sample()
        phone {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Evitar"))
            touch("Evitar")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Bebidas azucaradas"))
            touch("Bebidas azucaradas")
            touch("Bebidas azucaradas")
            onNodeWithText("Ha ocurrido 2 veces").assertExists()
            touchIcon("Bebidas azucaradas: quitar una vez")
            onNodeWithText("Ha ocurrido 1 vez").assertExists()
            touchIcon("Bebidas azucaradas: quitar una vez")
            onNodeWithText("Toca solo si ocurre").assertExists()
        }
        assertEquals(emptyList(), db.snapshot.records.of("Bebidas azucaradas"))
    }

    @Test fun aNewDateReplacesWhatWasPostponed() {
        sample()
        phone {
            runOnIdle {
                store.postpone(store.data.agenda.today(store.today).pending.first { it.action.id == "Pagar" }, LocalDate(2026, 3, 20))
                store.reschedule(store.data.actions.getValue("Pagar"), due = store.today)
            }
            onNodeWithText("Pagar el recibo del agua").assertExists()
            runOnIdle { store.reschedule(store.data.actions.getValue("Pagar"), due = null) }
            onNodeWithText("Pagar el recibo del agua").assertDoesNotExist()
        }
    }

    @Test fun whatHasNoPlaceCanBeFound() {
        db.write {
            put(Area("casa", "Hogar"))
            put(Action("a", "Aprender a coser", start, status = mapOf(start to Status.PAUSED)))
            put(Action("b", "Regar", start, place = "casa"))
            put(Action("c", "De un área borrada", start, place = "gone"))
        }
        phone {
            touch("Áreas")
            touch("Sin sitio")
            onNodeWithText("Aprender a coser").assertExists()
            onNodeWithText("De un área borrada").assertExists()
            onNodeWithText("Regar").assertDoesNotExist()
            shot("loose")
        }
    }

    @Test fun severalActionsMoveAtOnce() {
        db.write {
            put(Tag("t", "t_casa"))
            put(Area("salud", "Salud"))
            put(Action("viejo", "Caminar", start, place = "salud", order = 7.0))
            for ((i, name) in listOf("Barrer", "Fregar").withIndex()) put(daily(name, Importance.IMPORTANT) { copy(tags = mapOf("t" to true), order = i.toDouble()) })
            put(daily("Meditar", Importance.ESSENTIAL))
            put(daily("Estirar", Importance.ESSENTIAL) { copy(order = 1.0) })
        }
        fun placeOf(name: String) = store.data.actions.getValue(name).place
        phone {
            touch("Áreas")
            touch("Sin sitio")
            touch("Mover varias a la vez")
            onNodeWithText("Elige qué mover").assertIsNotEnabled()
            touch("#t_casa (2)")
            shot("move")
            touch("Mover 2")
            touch("En un área nueva")
            // The name comes from the tag.
            touch("Aceptar")
            waitForIdle()
            val area = store.data.areas.values.single { it.name == "Casa" }
            assertEquals(listOf(area.id, area.id, null), listOf(placeOf("Barrer"), placeOf("Fregar"), placeOf("Meditar")))
            touch("Deshacer")
            waitForIdle()
            assertEquals(listOf(null, null), listOf(placeOf("Barrer"), placeOf("Fregar")))
            assertTrue(store.data.areas.keys == setOf("salud"))

            touch("Meditar")
            touch("Estirar")
            touch("Mover 2")
            touch("Salud")
            waitForIdle()
            assertEquals(listOf("viejo", "Meditar", "Estirar"), store.data.actions.values.filter { it.place == "salud" }.sortedBy { it.order }.map { it.id })
            onNodeWithText("Meditar").assertDoesNotExist()

            // With nothing left to move, it goes back.
            touch("Todas (2)")
            touch("Mover 2")
            touch("Salud")
            waitForIdle()
            onNodeWithText("Mover varias").assertDoesNotExist()
        }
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
        val old = LocalDate(2026, 2, 1)
        db.write { put(daily("Tocar el piano", Importance.IMPORTANT) { copy(created = old, routine = mapOf(old to routine.values.single())) }) }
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

    @Test fun theExampleAreasCanComeLater() {
        db.write { put(Area("s", "Salud")) }
        phone {
            touch("Áreas")
            touchIcon("Más opciones")
            touch("Áreas de ejemplo")
            touch("Hogar")
            touch("Dinero")
            touch("Añadir")
            waitForIdle()
            assertEquals(listOf("Salud", "Hogar", "Dinero"), store.data.areas.values.sortedBy { it.order }.map { it.name })
            onNodeWithText("Dinero").assertExists()
            touch("Deshacer")
            assertEquals(1, store.data.areas.size)
        }
    }

    @Test fun projectsAndGoalsAlsoStartFromTheAreas() {
        sample()
        phone {
            touch("Áreas")
            onNodeWithText("Proyecto: Tomar medidas").assertExists()
            shot("areas-menu")
            touchIcon("Más opciones")
            touch("Nuevo proyecto")
            onNodeWithText("¿En qué área va el proyecto?").assertExists()
            onAllNodesWithText("Salud").onLast().performClick()
            onNode(hasSetTextAction()).performTextInput("Correr diez kilómetros")
            touch("Aceptar")
            waitForIdle()
            assertEquals("salud", store.data.projects.values.single { it.name == "Correr diez kilómetros" }.place)
            touchIcon("Volver")
            touchIcon("Más opciones")
            touch("Nuevo objetivo")
            onAllNodesWithText("Sin sitio").onLast().performClick()
            onNode(hasSetTextAction()).performTextInput("Dormir mejor")
            touch("Aceptar")
            waitForIdle()
            assertNull(store.data.goals.values.single().place)
        }
    }

    @Test fun advancingIsEnoughForToday() {
        sample()
        db.write { put(daily("Tarea diaria", Importance.IMPORTANT)) }
        phone {
            touch("Elegir la tarea del día")
            touch("Pedir cita en la peluquería")
            shot("task-of-the-day")
            touch("He avanzado")
            shot("task-routine")
            onAllNodesWithText("Tarea diaria").onLast().performClick()
            waitForIdle()
            assertEquals("Tarea diaria", store.data.settings.taskRoutine)
            onNodeWithText("He avanzado").assertDoesNotExist()
            onNodeWithText("Elegir la tarea del día").assertDoesNotExist()
            onNodeWithText("Tarea diaria").assertDoesNotExist()
            onNodeWithText("Hechas").performScrollTo().performClick()
            shot("today-done")
            onNodeWithText("Tarea diaria").performScrollTo().assertIsOn()
            onNodeWithText("Pedir cita en la peluquería").performScrollTo().assertIsOn()
            assertTrue(gtd.core.Agenda.isOpen(store.data.actions.getValue("Cita"), store.data.records))
            assertTrue(store.data.agenda.next(store.today).none { it.id == "Cita" })

            // A touch takes both back. The message with Undo is over the row for a few seconds.
            onNodeWithText("Pedir cita en la peluquería").performSemanticsAction(SemanticsActions.OnClick)
            onNodeWithText("He avanzado").performScrollTo().assertExists()
            assertTrue(store.data.agenda.today(store.today).done.isEmpty())
            touch("He avanzado")
            waitForIdle()
            assertEquals(listOf("Tarea diaria"), store.data.agenda.today(store.today).done.map { it.action.id })
        }
        time = LocalDateTime(2026, 3, 12, 9, 0)
        phone {
            touch("Seguir con «Pedir cita en la peluquería»")
            touch("Pedir cita en la peluquería")
            waitForIdle()
            // Finishing it also counts as having worked on it.
            assertEquals(setOf("Tarea diaria", "Cita"), store.data.agenda.today(store.today).done.map { it.action.id }.toSet())
            onNodeWithText("Elegir la tarea del día").assertDoesNotExist()
            touch("Deshacer")
            waitForIdle()
            assertTrue(store.data.agenda.today(store.today).done.isEmpty())
            onNodeWithText("He avanzado").assertExists()
        }
    }

    @Test fun advancingWithoutARoutine() {
        db.write { put(Action("x", "Escribir el informe", start)) }
        phone {
            runOnIdle { store.chooseTaskOfTheDay(store.data.actions.getValue("x")) }
            touch("He avanzado")
            waitForIdle()
            assertEquals(listOf("x"), store.data.agenda.today(store.today).advanced.map { it.id })
            touch("Deshacer")
            waitForIdle()
            assertTrue(store.data.agenda.today(store.today).advanced.isEmpty())
            // From the widget, too.
            runOnIdle {
                store.advance(store.data.actions.getValue("x"))
                assertTrue(store.widgetRows().single().isDone)
                store.touchWidgetRow("x", wasDone = true)
                assertFalse(store.widgetRows().single().isDone)
            }
        }
    }

    @Test fun whatAdvancesForDaysAsksForTheNextStep() {
        db.write {
            put(Action("x", "Escribir el informe", start))
            for (day in 9..11) put(DayChoice("2026-03-$day".replace("-9", "-09"), task = "x", advanced = mapOf("x" to true)))
        }
        phone {
            runOnIdle {
                assertEquals(listOf("x"), store.review.dragging.map { it.id })
                nav.open(Route.WeeklyReview)
                store.goToReviewStep(Horizon.WEEK, 3)
            }
            onNodeWithText("Tareas que se alargan").assertExists()
            write("¿Cuál es el siguiente paso concreto?", "Hacer el índice")
            onNodeWithText("Apuntado en Siguientes: Hacer el índice").assertExists()
            shot("review-dragging")
        }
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
            touch("Jardín")
            assertEquals("Jardín", db.snapshot.areas.getValue("jardin").name)
        }
    }

    @Test fun settingsAndLimits() {
        sample()
        phone {
            touchIcon("Más opciones")
            touch("Ajustes")
            shot("settings")
            touch("Planificación")
            onNodeWithText("Cada día por separado").performScrollTo().performClick()
            onNodeWithText("Miércoles").performScrollTo().performClick()
            onNode(hasSetTextAction() and hasText("Minutos")).performTextReplacement("30")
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
            touch("Hogar (2)")
            onNodeWithText("Tu proyecto «Hogar» se convertirá en").assertExists()
            shot("import-project")
            onAllNodesWithText("Un área").onLast().performClick()
            onNodeWithText("Importar").performScrollTo().performClick()
            // The examples, without the one there is already.
            onNodeWithText("Ya tienes: Hogar.").assertExists()
            shot("example-areas")
            onNodeWithText("Hogar").assertDoesNotExist()
            onNodeWithText("Añadir").assertIsNotEnabled()
            touch("Ahora no")
            onNodeWithText("Meditar").assertExists()
            assertEquals(setOf("jardin"), store.data.tags.values.map { it.name }.toSet())
            assertEquals(setOf("Meditar", "Pintar la valla"), store.data.actions.values.map { it.name }.toSet())
            assertEquals(4, store.imported.size)
            runOnIdle { store.undoImport() }
            assertTrue(store.data.actions.isEmpty() && store.data.areas.isEmpty() && store.imported.isEmpty())
        }
    }

    private class FakeSync(val folderHasData: Boolean) : SyncControl {
        override var view by mutableStateOf(SyncView())
        val used = ArrayList<String>()
        override suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit) {
            if ("." !in address) throw SyncException(Problem.NotWebDav)
            view = view.copy(connecting = Connecting(isWaiting = true))
        }
        fun acceptInTheBrowser() { view = view.copy(connecting = Connecting(isWaiting = false, folder = "Urdimbre", hasData = folderHasData)) }
        override suspend fun connect(address: String, user: String, password: String, folder: String) = acceptInTheBrowser()
        override suspend fun resume() = Unit
        override fun openBrowserAgain(openBrowser: (String) -> Unit) = Unit
        override fun cancelConnecting() { view = view.copy(connecting = null) }
        override suspend fun folders(path: String) = if (path.isEmpty()) listOf("Datos", "Fotos") else emptyList()
        private fun inside(path: String) = if (path.isEmpty()) "Urdimbre" else "$path/Urdimbre"
        override suspend fun chooseFolder(path: String) { view = view.copy(connecting = view.connecting?.copy(folder = inside(path))) }
        override suspend fun moveTo(path: String): SyncResult {
            view = view.copy(folder = inside(path), oldFolder = view.folder)
            return SyncResult(0, 0)
        }
        override suspend fun deleteOldFolder(): SyncResult {
            view = view.copy(oldFolder = null)
            return SyncResult(0, 0)
        }
        private fun finish(password: String): SyncResult {
            used += password
            if (password == "wrong") return SyncResult(0, 0, Problem.WrongPassword)
            view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = view.connecting?.folder ?: view.folder)
            return SyncResult(0, 0)
        }
        override suspend fun start(password: String) = finish(password)
        override suspend fun sync() = SyncResult(0, 0)
        override suspend fun changePassword(password: String) = finish(password)
        override suspend fun enterNewPassword(password: String) = finish(password)
        /** Why the list of tasks cannot be deleted. */
        var obstacle: Problem? = null
        override suspend fun disconnect(leavingTheTasks: Boolean): Problem? {
            if (!leavingTheTasks) obstacle?.let { return it }
            view = SyncView()
            return null
        }
        override fun suggestPassword() = "uno dos tres cuatro cinco seis"
        override fun isAcceptable(password: String) = password.length >= 12
        override fun writeCopy(password: String) = ByteArray(0)
        override suspend fun readCopy(password: String, bytes: ByteArray) = SyncResult(0, 0)
    }

    private fun withSync(sync: FakeSync, test: ComposeUiTest.() -> Unit) =
        phone(platform = object : Platform.Bare() { override val sync = sync }, test = test)

    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    @Test fun appointmentsOnlyWhenAskedFor() {
        val calendar = object : PhoneCalendar {
            var isAllowed = false
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { onAnswer(isAllowed) }
            override suspend fun calendars() = listOf(CalendarName("1", "Personal", "yo"), CalendarName("2", "Cumpleaños", "yo"))
            override suspend fun appointments(day: LocalDate, without: Set<String>) = listOfNotNull(
                Appointment("Dentista", LocalTime(17, 30), LocalTime(18, 0)),
                Appointment("Desayuno", LocalTime(8, 0), LocalTime(8, 30)),
                Appointment("Cumple de Ana", null, null).takeIf { "2" !in without },
            )
            override fun open(day: LocalDate) = Unit
        }
        sample()
        phone(platform = object : Platform.Bare() { override val calendar = calendar }) {
            onNodeWithText("Dentista", substring = true).assertDoesNotExist()
            runOnIdle { store.showAppointments(true) }
            // What has already ended goes away.
            onNodeWithText("Cumple de Ana · 17:30 Dentista").assertExists()
            touchIcon("Día anterior")
            onNodeWithText("Cumple de Ana · 8:00 Desayuno · 17:30 Dentista").assertExists()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.FEATURES)) }
            onNodeWithText("Calendarios").performScrollTo().performClick()
            shot("calendars")
            touch("Cumpleaños")
            touch("Listo")
            runOnIdle { nav.back() }
            onNodeWithText("8:00 Desayuno · 17:30 Dentista").assertExists()
        }
    }

    @Test fun proposalsWaitForThePerson() {
        sample()
        val action = db.snapshot.actions.values.first { !it.isRoutine && it.steps.isEmpty() }
        fun propose(proposal: Proposal) = db.write { put(proposal.copy(by = "Claude", time = millis++)) }
        propose(Proposal("1", start, ProposalKind.NEW_PROJECT, name = "Fiesta", steps = listOf("Invitar", "Comprar"), reason = "Hay un cumpleaños"))
        propose(Proposal("2", start, ProposalKind.CHANGE, action = action.id, name = "Otro nombre", minutes = 25))
        propose(Proposal("3", start, ProposalKind.DONE, action = action.id))
        propose(Proposal("4", start, ProposalKind.DONE, action = action.id))
        propose(Proposal("5", start, ProposalKind.SOMEDAY, action = "deleted"))
        val before = db.snapshot
        phone {
            touch("Siguientes")
            touch("Bandeja")
            onNodeWithText("Propuesta de «Claude»").assertExists()
            onNodeWithText("Por qué: Hay un cumpleaños").assertExists()
            shot("proposal")
            touch("Aceptar")
            runOnIdle { assertEquals(before, store.data, "Nobody accepts what has only just appeared") }
            accept()
            // The second of two quick touches falls on the next proposal, which has not been read.
            onNodeWithText("Aceptar").performClick()
            runOnIdle { assertEquals(4, store.data.proposals.size) }
            runOnIdle {
                val project = store.data.projects.values.single { it.name == "Fiesta" }
                assertEquals(listOf("Invitar", "Comprar"), store.data.actions.values.filter { it.place == project.id }.sortedBy { it.order }.map { it.name })
            }
            onNodeWithText("Nombre: ${action.name} → Otro nombre").assertExists()
            shot("proposal-change")
            accept()
            runOnIdle { assertEquals(25, store.data.actions.getValue(action.id).minutes) }
            accept()
            // Done already with the one before.
            onNodeWithText("Ya no se puede", substring = true).assertExists()
            onNodeWithText("Aceptar").assertDoesNotExist()
            touch("Descartar")
            touch("Descartar")
            runOnIdle { assertEquals(0, store.data.proposals.size) }
        }
        assertEquals(before.captures, store.data.captures, "Notes are left alone")
    }

    @Test fun aProposalAloneShowsTheInbox() {
        sample()
        db.write {
            before.captures.values.forEach { delete(it) }
            put(Proposal("1", start, ProposalKind.NEW_ACTION, name = "Regar"))
        }
        phone {
            touch("Siguientes")
            touch("Bandeja")
            accept()
            runOnIdle { assertTrue(store.data.actions.values.any { it.name == "Regar" }) }
        }
    }

    @Test fun acceptingADateReplacesTheDayItWasPutOffTo() {
        sample()
        phone {
            runOnIdle {
                val today = store.today
                val action = store.newAction("Llamar").copy(due = today)
                store.save(action)
                store.postpone(store.data.agenda.today(today).pending.single { it.action.id == action.id }, today.plus(20, DateTimeUnit.DAY))
                fun isToday() = store.data.agenda.today(today).pending.any { it.action.id == action.id }
                assertEquals(false, isToday())
                val proposal = Proposal("p", today, ProposalKind.CHANGE, action = action.id, due = today, visibleFrom = today)
                store.save(proposal)
                val undo = store.accept(proposal).second
                assertTrue(isToday())
                undo()
                assertEquals(false, isToday())
            }
        }
    }

    @Test fun acceptingCanBeUndone() {
        sample()
        phone {
            val action = store.data.actions.values.first { !it.isRoutine }
            for (kind in ProposalKind.entries) runOnIdle {
                val proposal = Proposal("p", start, kind, name = "Nombre", action = action.id, steps = listOf("Uno"))
                store.save(proposal)
                val before = store.data
                store.accept(proposal).second()
                for (k in Kinds.all) assertEquals(before.all(k), store.data.all(k), "$kind")
                assertTrue(Agenda.isOpen(action, store.data.records))
                store.delete(proposal)
            }
        }
    }

    @Test fun aWeekLeftOutCanBeTakenBackLater() {
        sample()
        db.write { put(store0().actions.getValue("Limpiar").copy(routine = mapOf(start to Routine(Cadence.Quota(3, Period.WEEK))))) }
        phone {
            fun isPending() = store.data.agenda.today(store.today).pending.any { it.action.id == "Limpiar" }
            touch("Con más margen")
            hold("Limpiar el horno")
            touch("Esta semana no")
            runOnIdle { assertEquals(false, isPending()) }
            runOnIdle { nav.open(Route.EditAction("Limpiar")) }
            onNodeWithText("Esta vez no toca").performClick()
            runOnIdle { assertTrue(isPending()) }
            onNodeWithText("Esta vez no toca").assertDoesNotExist()
        }
    }

    @Test fun withADateItIsAlreadyAnAction() {
        sample()
        phone {
            touchIcon("Capturar")
            onNode(hasSetTextAction()).performTextInput("Comprar pan\nIntegral")
            touch("Mañana")
            shot("capture-date")
            touch("Guardar y escribir otra")
            onNode(hasSetTextAction()).performTextInput("Una idea")
            touch("Guardar")
            runOnIdle {
                val bread = store.data.actions.values.single { it.name == "Comprar pan" }
                assertEquals(LocalDate(2026, 3, 12) to "Integral", bread.due to bread.note)
                assertTrue(store.inbox.any { it.text == "Una idea" })
            }
        }
    }

    @Test fun aRestPausesUntilTheDayOfComingBack() {
        sample()
        phone {
            fun essentialAndOther() = store.data.agenda.today(store.today).pending.map { it.action.importance }.let { all ->
                all.any { it == Importance.ESSENTIAL } to all.any { it != Importance.ESSENTIAL }
            }
            runOnIdle { assertEquals(true to true, essentialAndOther()) }
            touchIcon("Más opciones")
            touch("Descansar hasta…")
            shot("rest")
            touch("Dejar solo lo esencial")
            runOnIdle { store.rest(Rest.ONLY_ESSENTIAL, LocalDate(2026, 3, 16)) }
            touch("Cancelar")
            onNodeWithText("Solo lo esencial hasta el", substring = true).assertExists()
            shot("resting")
            runOnIdle { assertEquals(true to false, essentialAndOther()) }
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16)) }
            runOnIdle { assertEquals(false to false, essentialAndOther()) }
            time = LocalDateTime(2026, 3, 16, 9, 0)
            runOnIdle { store.refreshDay() }
            onNodeWithText("Volver ya").assertDoesNotExist()
            runOnIdle { assertEquals(true to true, essentialAndOther()) }
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 20)) }
            touch("Volver ya")
            runOnIdle { assertEquals(true to true, essentialAndOther()) }
            // The days off are not misses.
            runOnIdle {
                val meditate = store.data.actionsInPlace.first { it.id == "Meditar" }
                assertEquals(0, store.data.agenda.consistency(meditate, LocalDate(2026, 3, 12), LocalDate(2026, 3, 15), store.today).missed)
            }
        }
    }

    @Test fun aRestCanBeginInThePastAndSayWhy() {
        sample()
        phone {
            fun missed() = store.data.agenda.consistency(store.data.actionsInPlace.first { it.id == "Meditar" }, start, LocalDate(2026, 3, 10), store.today).missed
            runOnIdle { assertEquals(9, missed()) }
            // An older rest, which a new one must not take away.
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 9), LocalDate(2026, 3, 8), "Viaje") }
            runOnIdle { assertEquals(8, missed()) }
            touchIcon("Más opciones")
            touch("Descansar hasta…")
            touch("Motivo")
            onNodeWithText("Viaje").assertExists()
            touch("Otro")
            onNode(hasSetTextAction()).performTextInput("Mudanza")
            touch("Aceptar")
            onNodeWithText("Mudanza").assertExists()
            shot("rest-reason")
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 5), LocalDate(2026, 3, 3), "Mudanza") }
            touch("Cancelar")
            // It is over, so today is a normal day, and the older one is still there.
            onNodeWithText("Volver ya").assertDoesNotExist()
            runOnIdle { assertEquals(6, missed()) }
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16), LocalDate(2026, 3, 10), "Enfermedad") }
            onNodeWithText("· Enfermedad", substring = true).assertExists()
            runOnIdle { assertEquals(listOf("Enfermedad", "Viaje", "Mudanza"), store.pastRestReasons) }
            touch("Volver ya")
            runOnIdle {
                assertEquals("", store.restReason)
                assertEquals(5, missed())
            }
        }
    }

    @Test fun whatIsNotedWhenDoingSomething() {
        db.write {
            put(daily("Mañana", Importance.ESSENTIAL))
            put(daily("Tarde", Importance.ESSENTIAL))
        }
        phone {
            fun marks(id: String) = store.data.records.of(id)
            hold("Mañana")
            touch("Ver detalle")
            touch("Más opciones")
            write("Añadir algo que anotar", "Energía")
            write("Añadir algo que anotar", "Pasos")
            onNodeWithText("Pasos").performScrollTo().performClick()
            onNode(hasText("Hasta") and hasSetTextAction()).performTextReplacement("30000")
            onNode(hasText("Desde") and hasSetTextAction()).performTextReplacement("40000")
            onNodeWithText("Guardar").assertIsNotEnabled()
            onNode(hasText("Desde") and hasSetTextAction()).performTextReplacement("0")
            shot("measure-dialog")
            touch("Guardar")
            onNodeWithText("de 0 a 30000").assertExists()
            shot("measures-of-action")
            runOnIdle { nav.back() }

            // The other one takes the same ones, with the same keys.
            hold("Tarde")
            touch("Ver detalle")
            touch("Más opciones")
            onNodeWithText("Lo mismo que «Mañana»").performScrollTo().performClick()
            runOnIdle {
                assertEquals(store.data.actions["Mañana"]!!.measures, store.data.actions["Tarde"]!!.measures)
                nav.back()
            }

            // Closing it does nothing.
            touch("Mañana")
            touch("Cancelar")
            runOnIdle { assertEquals(0, marks("Mañana").size) }
            touch("Mañana")
            touchIcon("Energía: 4")
            onNode(hasText("Pasos, de 0 a 30000") and hasSetTextAction()).performTextInput("40000")
            onNodeWithText("Hecho").assertIsNotEnabled()
            onNode(hasText("Pasos, de 0 a 30000") and hasSetTextAction()).performTextReplacement("")
            onNode(hasText("Nota") and hasSetTextAction()).performTextInput("He dormido bien")
            shot("noting")
            touch("Hecho")
            val energy = store.data.actions["Mañana"]!!.measuresAsked.first().first
            runOnIdle {
                val mark = marks("Mañana").single()
                assertEquals(mapOf(energy to 4), mark.measures) // What is blank is missing, not zero.
                assertEquals("He dormido bien", mark.note)
            }

            // What was noted can be changed afterwards, or taken back.
            touch("Hechas")
            onNodeWithText("Energía 4 · He dormido bien").assertExists()
            shot("noted")
            touch("Mañana")
            touchIcon("Energía: 2")
            touch("Guardar")
            onNodeWithText("Deshacer").assertDoesNotExist()
            runOnIdle { assertEquals(mapOf(energy to 2), marks("Mañana").single().measures) }
            // With another scale since then, the note can still be changed, and the value stays.
            runOnIdle { store.data.actions["Mañana"]!!.let { store.save(it.copy(measures = it.measures.mapValues { (_, m) -> m.copy(from = 3, to = 9) })) } }
            touch("Mañana")
            onNodeWithText("Guardar").assertIsEnabled()
            touch("Guardar")
            runOnIdle { assertEquals(mapOf(energy to 2), marks("Mañana").single().measures) }
            runOnIdle { store.data.actions["Mañana"]!!.let { store.save(it.copy(measures = it.measures.mapValues { (_, m) -> m.copy(from = 1, to = 5) })) } }
            runOnIdle { nav.open(Route.History("Mañana")) }
            onNodeWithText("Energía, media de 28 días").assertExists()
            onNodeWithText("Energía 2 · He dormido bien").assertExists()
            shot("noted-history")

            // What is no longer asked for keeps its name in what was noted.
            runOnIdle { nav.open(Route.EditAction("Mañana")) }
            onNodeWithText("Energía").performScrollTo().performClick()
            touch("Dejar de anotarlo")
            onNodeWithText("Energía").assertDoesNotExist()
            runOnIdle { nav.open(Route.History("Mañana")) }
            onNodeWithText("Energía 2 · He dormido bien").assertExists()
            runOnIdle { nav.open(Tab.TODAY) }
            touch("Mañana")
            touch("Quitar de hechas")
            runOnIdle { assertEquals(0, marks("Mañana").size) }
        }
        // Everything is as it was after opening the app again.
        reopen()
        assertEquals(2, db.snapshot.actions["Mañana"]!!.measures.size)
    }

    @Test fun changingWhatWasNotedKeepsTheMarkOfTheTaskOfTheDay() {
        db.write {
            put(daily("Diaria", Importance.ESSENTIAL) { copy(measures = mapOf("e" to Measure("Energía"))) })
            put(Action("Informe", "Informe", start))
            put(Settings(taskRoutine = "Diaria"))
        }
        store = AppStore(db) { time }
        val report = store.data.actions["Informe"]!!
        store.chooseTaskOfTheDay(report)
        store.advance(report)
        store.note(store.data.agenda.today(store.today).done.single(), mapOf("e" to 3), "")
        assertEquals(mapOf("e" to 3), store.data.records.of("Diaria").single().measures)
        store.takeBackAdvance(report)
        assertEquals(0, store.data.records.of("Diaria").size)
    }

    @Test fun theComingDaysLeaveOutTheDailyOnes() {
        sample()
        db.write {
            put(Action("tren", "Tren a Bilbao", start, due = LocalDate(2026, 3, 14), time = LocalTime(8, 15)))
            put(Action("itv", "Pasar la ITV", start, due = LocalDate(2026, 6, 1)))
            put(Action("alquiler", "Pagar el alquiler", start, routine = mapOf(start to Routine(Cadence.Every(1, Period.WEEK, LocalDate(2026, 3, 12))))))
        }
        phone {
            touchIcon("Próximos días")
            shot("upcoming")
            onNodeWithText("Tren a Bilbao").assertExists()
            assertEquals(2, onAllNodesWithText("Pagar el alquiler").fetchSemanticsNodes().size)
            onNodeWithText("Pasar la ITV").assertExists()
            onNodeWithText("Meditar").assertDoesNotExist()
            onNodeWithText("Tren a Bilbao").performClick()
            onNodeWithText("8:15").assertExists()
        }
    }

    @Test fun aReminderOfYesterdayIsDoneForYesterday() {
        sample()
        phone {
            time = LocalDateTime(2026, 3, 12, 9, 0)
            runOnIdle { store.completeFor(LocalDate(2026, 3, 11), "Meditar") }
            runOnIdle {
                assertTrue(store.data.agenda.today(LocalDate(2026, 3, 11)).done.any { it.action.id == "Meditar" })
                assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Meditar" })
            }
        }
    }

    @Test fun daysAreLeftForOtherProgramsOnlyAfterTheWarning() {
        sample()
        val days = object : DaysControl {
            override var view by mutableStateOf(DaysView(isPossible = true))
            override suspend fun share(sharing: DaySharing, folder: String): Problem? {
                view = view.copy(sharing = sharing, folder = folder)
                return null
            }
            override suspend fun stop(): Problem? = Problem.Offline
        }
        phone(platform = object : Platform.Bare() { override val days = days }) {
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Datos y copias")
            onNodeWithText("Registro para otros programas").performScrollTo().performClick()
            onNodeWithText("no van cifrados", substring = true).assertExists()
            shot("days")
            touch("Lo que anotas con números")
            onNodeWithText("Salud").performScrollTo().performClick()
            touch("Carpeta")
            onNode(hasSetTextAction()).performTextReplacement("../x")
            onNodeWithText("Aceptar").assertIsNotEnabled()
            onNode(hasSetTextAction()).performTextReplacement("Datos/días")
            touch("Aceptar")
            onNodeWithText("Compartir sin cifrar").performScrollTo().performClick()
            runOnIdle { assertEquals(DaysView(true, DaySharing(setOf("salud"), withMeasures = true), "Datos/días"), days.view) }
            onNodeWithText("Guardar los cambios").assertDoesNotExist()
            onNodeWithText("Dejar de compartir y borrar los archivos").performScrollTo().performClick()
            onNodeWithText("No hay conexión con tu servidor. Se volverá a intentar.").assertExists()
        }
    }

    @Test fun aTaskIsOfferedByTheOrderOfThePerson() {
        sample()
        db.write { put(Tag("t", "recados")); put(Action("Zapatos", "Recoger los zapatos", start, tags = mapOf("t" to true))) }
        phone {
            onNodeWithText("Tarea del día: ¿", substring = true).assertDoesNotExist()
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Funciones")
            onNodeWithText("Proponer una según un orden").performScrollTo().performClick()
            touch("Añadir un área o una etiqueta")
            touch("Hogar")
            touch("Añadir un área o una etiqueta")
            touch("#recados")
            shot("task-order")
            runOnIdle { assertEquals("Medidas", store.data.taskByOrder(store.today)?.id) }
            touchIcon("Subir #recados")
            runOnIdle { assertEquals(listOf("t", "casa"), store.data.settings.taskOrder) }
            repeat(3) { runOnIdle { nav.back() } }
            shot("task-offered")
            onNodeWithText("Tarea del día: ¿«Recoger los zapatos»?").performScrollTo().performClick()
            runOnIdle { assertEquals("Zapatos", store.data.days[store.today.toString()]?.task) }
        }
    }

    @Test fun tasksAreSharedOnlyAfterTheWarning() {
        sample()
        val tasks = object : TasksControl {
            override var view by mutableStateOf(TasksView(isPossible = true))
            override suspend fun share(privateAreas: Set<String>, withNotes: Boolean): Problem? {
                view = view.copy(isOn = true, privateAreas = privateAreas, withNotes = withNotes)
                return null
            }
            override suspend fun stop(): Problem? = Problem.Offline
        }
        phone(platform = object : Platform.Bare() { override val tasks = tasks }) {
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Datos y copias")
            onNodeWithText("Tareas en Nextcloud").performScrollTo().performClick()
            onNodeWithText("no va cifrada", substring = true).assertExists()
            touch("Salud")
            shot("tasks")
            onNodeWithText("Compartir sin cifrar").performScrollTo().performClick()
            runOnIdle { assertEquals(TasksView(true, true, setOf("salud")), tasks.view) }
            onNodeWithText("Guardar los cambios").assertDoesNotExist()
            onNodeWithText("Dejar de compartir y borrar la lista").performScrollTo().performClick()
            onNodeWithText("No hay conexión con tu servidor. Se volverá a intentar.").assertExists()
        }
    }

    @Test fun aTimeAsksForPermissionOnlyOnce() {
        sample()
        var asked = 0
        val reminders = object : Reminders {
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { asked++; onAnswer(true) }
            override val areOnTime = false
            override fun askToBeOnTime() = Unit
        }
        phone(platform = object : Platform.Bare() { override val reminders = reminders }) {
            runOnIdle { assertEquals(null, store.remindsHere) }
            repeat(2) {
                onNodeWithText("Meditar").performTouchInput { longClick() }
                touch("Ver detalle")
                onNodeWithText("Hora").performClick()
                shot("time")
                touch("Aceptar")
                touchIcon("Volver")
                onNodeWithText("9:00", substring = true).assertExists()
            }
            runOnIdle { assertEquals(1 to true, asked to store.remindsHere) }
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Funciones")
            onNodeWithText("Permitir la hora exacta").performScrollTo().assertExists()
            shot("reminders")
            onNodeWithText("Avisos en este teléfono").performScrollTo().performClick()
            runOnIdle { assertEquals(false, store.remindsHere) }
        }
    }

    @Test fun linksLeadToWhatTheyName() {
        sample()
        val copied = ArrayList<String>()
        phone(platform = object : Platform.Bare() { override fun copy(text: String) { copied += text } }) {
            touch("Áreas")
            touch("Reformar el baño")
            touchIcon("Más opciones")
            touch("Copiar enlace")
            runOnIdle { assertEquals(listOf("urdimbre://place/bano"), copied) }
        }
        val nav = Navigator()
        nav.follow("place", "bano")
        assertEquals(Route.ShowPlace("bano"), nav.route)
        nav.follow("review", null)
        assertEquals(Tab.REVIEW to null, nav.tab to nav.route)
        nav.follow("delete", "bano")
        assertEquals(Tab.REVIEW to null, nav.tab to nav.route)
    }

    @Test fun saysWhenItCannotSave() {
        sample()
        phone {
            // What happens when the phone is full, as seen from here: the write fails.
            runOnIdle { db.close() }
            touch("Meditar")
            onNodeWithText("No se ha guardado").assertExists()
            touch("Entendido")
            onNodeWithText("Meditar").assertIsOff()
        }
        reopen()
    }

    @Test fun aGoalFromVagueToFirstAction() {
        sample()
        phone {
            touch("Áreas")
            touch("Hogar")
            onNodeWithText("Nuevo objetivo").performScrollTo().performClick()
            onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Tener un bonsái")
            touch("Aceptar")
            touch("Concretar")
            fun answer(text: String) {
                onNode(hasSetTextAction()).performTextInput(text)
                touch("Siguiente")
            }
            answer("Que pase el primer invierno")
            answer("Brota en primavera")
            // Leaving halfway keeps what was answered.
            touchIcon("Volver")
            touch("Seguir concretando")
            onNode(hasSetTextAction() and hasText("Horas")).performTextInput("1,5")
            onNode(hasSetTextAction() and hasText("Minutos")).performTextInput("10")
            touchIcon("Volver")
            runOnIdle { assertEquals("100", store.data.goals.values.single().answers["ACHIEVABLE"]) }
            touch("Seguir concretando")
            onNode(hasSetTextAction() and hasText("Horas")).assertTextContains("1")
            onNode(hasSetTextAction() and hasText("Minutos")).assertTextContains("40")
            shot("concretize-time")
            touch("Siguiente")
            shot("concretize")
            touch("Saltar")
            touch("En 6 meses")
            touch("Siguiente")
            onNode(hasSetTextAction()).performTextInput("Elegir el árbol")
            touch("Crear la meta")
            onNodeWithText("Que pase el primer invierno").assertExists()
            shot("goal")
            val goal = store.data.goals.values.single()
            assertEquals(100, goal.current!!.value.minutesPerWeek)
            assertEquals(LocalDate(2026, 9, 11), goal.current!!.value.checkOn)
            assertEquals(goal.id, store.data.actions.values.single { it.name == "Elegir el árbol" }.goals.keys.single())
            touch("Cumplida")
            onNodeWithText("Metas anteriores").performScrollTo().assertExists()
        }
    }

    @Test fun attributesAndCoins() {
        sample()
        db.write {
            put(store0().settings.copy(attributes = true, coins = true))
            put(Attribute("f", "Fuerza"))
            put(Prize("cine", "Tarde de cine", 5))
            put(store0().actions.getValue("Meditar").copy(gains = mapOf(start to Gain(mapOf("f" to 2), coins = 6))))
        }
        phone {
            touch("Meditar")
            touch("Revisión")
            onNodeWithText("Atributos").performScrollTo().performClick()
            touch("Fuerza")
            onNodeWithText("Meditar: +2").assertExists()
            shot("attributes")
            touchIcon("Volver")
            onNodeWithText("Recompensas").performScrollTo().performClick()
            onNodeWithText("6 monedas").assertExists()
            shot("prizes")
            touch("Tarde de cine")
            touch("Canjear")
            onNodeWithText("1 moneda").assertExists()
            touch("Deshacer")
            onNodeWithText("6 monedas").assertExists()
        }
    }

    @Test fun anAreaProposesWhatItsNewActionsGive() {
        sample()
        db.write {
            put(store0().settings.copy(attributes = true))
            put(Attribute("f", "Fuerza"))
        }
        phone {
            touch("Áreas")
            touch("Hogar")
            onNodeWithText("Las acciones nuevas suman").performClick()
            touchIcon("Fuerza: más")
            touch("Listo")
            onNodeWithText("Fuerza +1").assertExists()
            // The project is inside the area, and keeps to it.
            runOnIdle { assertEquals(mapOf(store.today to Gain(mapOf("f" to 1))), store.newAction("Pintar", "bano").gains) }
            runOnIdle { assertEquals(emptyMap(), store.newAction("Correr", "salud").gains) }
        }
    }

    private fun store0() = db.snapshot

    @Test fun theMonthGoesOnFromTheWeek() {
        sample()
        db.write {
            put(Goal("g", "Aprender guitarra", LocalDate(2026, 2, 1), milestones = mapOf("m" to Milestone("Tocar una canción", LocalDate(2026, 2, 1)))))
            put(Action("old", "Algo de febrero", LocalDate(2026, 2, 3)))
            put(Plan("week-2026-02-16", learned = "Los jueves, nada pesado"))
        }
        phone {
            touch("Revisión")
            onNodeWithText("Revisión de febrero").performClick()
            onNodeWithText("«Los jueves, nada pesado»").assertExists()
            shot("month")
            touch("Siguiente")
            onNodeWithText("Aprender guitarra").assertExists()
            shot("month-goals")
            touch("Siguiente")
            onNodeWithText("Marzo").assertExists()
            touch("Meta: Tocar una canción")
            touch("Terminar")
            onNodeWithText("Resultados de marzo").performScrollTo().assertExists()
            assertEquals("Tocar una canción", store.data.plans.getValue("month-2026-03-01").outcomes.values.single().text)
        }
    }

    @Test fun theLastStepCompletes() {
        sample()
        phone {
            runOnIdle {
                val action = store.data.actions.getValue("Maleta")
                store.toggleStep(action, "1")
                assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Maleta" })
                store.toggleStep(store.data.actions.getValue("Maleta"), "2")
                assertTrue(store.data.agenda.today(store.today).done.any { it.action.id == "Maleta" })
            }
        }
    }

    @Test fun theStepsOfARoutineStartAgainEachDay() {
        sample()
        db.write { put(store0().actions.getValue("Meditar").copy(steps = mapOf("1" to Step("Sentarse"), "2" to Step("Respirar", 1.0)))) }
        fun done() = store.data.agenda.today(store.today).pending.first { it.action.id == "Meditar" }.action.steps.values.count { it.done }
        phone {
            runOnIdle {
                fun toggle(step: String) = store.toggleStep(store.data.actions.getValue("Meditar"), step)
                toggle("1")
                assertEquals(1, done())
                time = LocalDateTime(2026, 3, 12, 9, 0)
                store.refreshDay()
                assertEquals(0, done())
                toggle("2")
                assertEquals(1, done())
                toggle("1")
                assertTrue(store.data.agenda.today(store.today).done.any { it.action.id == "Meditar" })
            }
        }
    }

    @Test fun ctrlEnterSavesTheCaptureWithItsDate() {
        sample()
        phone {
            touchIcon("Capturar")
            onNode(hasSetTextAction()).performTextInput("Regar")
            touch("Hoy")
            onNode(hasSetTextAction()).performKeyInput { withKeyDown(Key.CtrlLeft) { repeat(3) { pressKey(Key.Enter) } } }
            waitForIdle()
            val saved = store.data.actions.values.single { it.name == "Regar" }
            assertEquals(store.today, saved.due)
            assertNull(nav.route)
        }
    }

    @Test fun onAComputerTheTextsDoNotSpeakOfAPhone() {
        assertEquals("Unir este teléfono", here("Unir este teléfono", "Join this phone"))
        Language.isOnComputer = true
        try {
            val sync = FakeSync(folderHasData = true)
            withSync(sync) {
                touch("Ya uso la app en otro dispositivo")
                field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
                touch("Conectar")
                runOnIdle { sync.acceptInTheBrowser() }
                onNodeWithText("Unir este ordenador").assertExists()
            }
            val all = listOf(Problem.AccessDenied, Problem.ConnectionLost, Problem.BadCertificate, Problem.PasswordChanged, Problem.UpdateNeeded, Problem.MissingChanges, Problem.Moved, Problem.PhoneFailed("x"))
            for (isSpanish in listOf(true, false)) {
                Language.isSpanish = isSpanish
                for (problem in all) explain(problem).let { assertFalse("fono" in it || "phone" in it, it) }
            }
        } finally {
            Language.isOnComputer = false
            Language.isSpanish = true
        }
    }

    @Test fun startSynchronising() {
        val sync = FakeSync(folderHasData = false)
        withSync(sync) {
            touch("Ya uso la app en otro teléfono")
            field("Dirección de tu Nextcloud").performTextInput("nube")
            shot("sync-connect")
            touch("Conectar")
            onNodeWithText("En esa dirección no hay un Nextcloud ni una carpeta WebDAV.").assertExists()
            field("Dirección de tu Nextcloud").performTextReplacement("nube.example.org")
            touch("Conectar")
            onNodeWithText("Paso 1 de 2", substring = true).assertExists()
            shot("sync-browser")
            runOnIdle { sync.acceptInTheBrowser() }
            onNodeWithText("Empezar a sincronizar").assertIsNotEnabled()
            touch("Carpeta")
            touch("Datos")
            onNodeWithText("Estará en: Datos / Urdimbre").assertExists()
            shot("sync-folder")
            touch("Elegir esta")
            onNodeWithText("Datos / Urdimbre").assertExists()
            touch("La he apuntado en papel")
            shot("sync-password")
            touch("Empezar a sincronizar")
            onNodeWithText("Con ana en nube.example.org").assertExists()
            assertEquals(listOf("uno dos tres cuatro cinco seis"), sync.used)
            shot("sync-connected")
            runOnIdle { sync.view = sync.view.copy(problem = Problem.PasswordChanged) }
            touch("Escribir la nueva contraseña")
            onNode(hasSetTextAction()).performTextInput("otra")
            onNodeWithText("Ver").assertExists()
            touch("Aceptar")
            waitForIdle()
            assertEquals("otra", sync.used.last())
            touchIcon("Volver")
        }
    }

    @Test fun aLostConnectionIsNotSilent() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView(problem = Problem.ConnectionLost)
        sample()
        phone(platform = object : Platform.Bare() { override val sync = sync }) {
            onNodeWithText("ha perdido la conexión", substring = true).performClick()
            shot("sync-lost")
            field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
            touch("Conectar")
            runOnIdle { sync.acceptInTheBrowser() }
            field("Contraseña de cifrado").performTextInput("right")
            touch("Unir este teléfono")
            onNodeWithText("Sincronizar ahora").assertExists()
            onNodeWithText("ha perdido la conexión", substring = true).assertDoesNotExist()
        }
    }

    @Test fun leavingIsPossibleWithoutTheServer() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0)
        sync.obstacle = Problem.Offline
        withSync(sync) {
            touch("Ya uso la app en otro teléfono")
            touch("Dejar de sincronizar")
            onAllNodesWithText("Dejar de sincronizar").onLast().performClick()
            onNodeWithText("seguirán en tu servidor sin cifrar", substring = true).assertExists()
            runOnIdle { assertNotNull(sync.view.place) }
            touch("Dejar de sincronizar igualmente")
            runOnIdle { assertNull(sync.view.place) }
        }
    }

    @Test fun joinFromASecondPhone() {
        val sync = FakeSync(folderHasData = true)
        withSync(sync) {
            touch("Ya uso la app en otro teléfono")
            field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
            touch("Conectar")
            runOnIdle { sync.acceptInTheBrowser() }
            field("Contraseña de cifrado").performTextInput("wrong")
            touch("Unir este teléfono")
            onNodeWithText("Esa contraseña no abre los datos.").assertExists()
            field("Contraseña de cifrado").performTextReplacement("right")
            touch("Unir este teléfono")
            onNodeWithText("Sincronizar ahora").assertExists()
        }
    }

    @Test fun theDataGoToAnotherFolder() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = "Urdimbre")
        withSync(sync) {
            touch("Ya uso la app en otro teléfono")
            touch("Carpeta")
            touch("Datos")
            touch("Elegir esta")
            onNodeWithText("Irán a Datos / Urdimbre", substring = true).assertExists()
            shot("sync-move")
            touch("Llevarlos")
            onNodeWithText("Tus datos están en la nueva carpeta").assertExists()
            onNodeWithText("La carpeta anterior, Urdimbre,", substring = true).assertExists()
            shot("sync-moved")
            touch("Borrarla ya")
            touch("Borrar")
            onNodeWithText("La carpeta anterior", substring = true).assertDoesNotExist()
            assertEquals("Datos/Urdimbre", sync.view.folder)
        }
    }

    @Test fun whatWasLeftHalfwayGoesOn() {
        val sync = FakeSync(folderHasData = false)
        sync.acceptInTheBrowser()
        sample()
        phone(platform = object : Platform.Bare() { override val sync = sync }) {
            touch("Falta un paso para empezar a sincronizar")
            onNodeWithText("Paso 2 de 2", substring = true).assertExists()
            touch("Cancelar")
            field("Dirección de tu Nextcloud").assertExists()
        }
    }

    @Test fun nextCanShowOnlySomeTagsOrHideThem() {
        sample()
        db.write {
            put(Tag("t1", "calle"))
            put(Tag("t2", "agenda"))
            put(Action("A", "Echar una carta", start, tags = mapOf("t1" to true)))
            put(Action("B", "Llamar al dentista", start, tags = mapOf("t2" to true)))
            put(Action("C", "Pasar por la óptica", start, tags = mapOf("t1" to true, "t2" to true)))
        }
        phone {
            touch("Siguientes")
            fun shown() = listOf("Echar una carta", "Llamar al dentista", "Pasar por la óptica", "Tomar medidas")
                .filter { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }.joinToString("") { it.take(1) }
            fun state(tag: String, state: String) = onNode(hasText(tag) and hasStateDescription(state)).assertExists()
            assertEquals("ELPT", shown())
            touch("Etiquetas")
            state("calle", "Sin filtro")
            touch("calle")
            state("calle", "Solo estas")
            touch("agenda")
            touch("agenda")
            state("agenda", "Ocultas")
            shot("tags-dialog")
            touch("Listo")
            assertEquals("E", shown())
            shot("tags-next")
            // The same three turns outside.
            fun turn(tag: String, state: String) = onNode(hasText(tag) and hasStateDescription(state)).performClick()
            turn("#calle", "Solo estas")
            turn("#calle", "Ocultas")
            assertEquals("ET", shown())
            turn("#agenda", "Ocultas")
            assertEquals("ELPT", shown())
        }
    }

    private fun withTags() = db.write {
        put(Tag("t1", "calle"))
        put(Tag("t2", "ordenador"))
        put(Action("A", "Echar una carta", start, Importance.IMPROVEMENT, tags = mapOf("t1" to true)))
        put(Action("B", "Comparar seguros del coche", start, Importance.ESSENTIAL, place = "casa", minutes = 30, tags = mapOf("t2" to true)))
        put(Action("C", "Recoger las gafas nuevas", start, place = "salud", minutes = 20, tags = mapOf("t1" to true)))
        put(Action("D", "Elegir plantas para la terraza", start, Importance.IMPROVEMENT, place = "jardin", tags = mapOf("t1" to true, "t2" to true)))
    }

    @Test fun nextCanBeGrouped() {
        sample()
        withTags()
        fun groups() = store.groupsOf(store.data.agenda.next(store.today), store.grouping).map { g -> g.title to g.actions.map { it.id }.sorted().joinToString("") }
        phone {
            touch("Siguientes")
            for ((name, by) in listOf("Por importancia" to "importance", "Por área" to "area", "Por etiqueta" to "tag")) {
                onNodeWithText(if (store.grouping == Grouping.NONE) "Agrupar" else nameOf(store.grouping)).performClick()
                if (by == "importance") shot("group-dialog")
                onAllNodesWithText(name).onLast().performClick()
                waitForIdle()
                when (by) {
                    "importance" -> assertEquals(listOf("Esencial" to "B", "Importante" to "CCitaMedidas", "Mejora" to "AD"), groups())
                    // The action of a project is in the area of the project.
                    "area" -> assertEquals(listOf("Salud" to "C", "Hogar" to "BMedidas", "Hogar · Jardín" to "D", "Sin área" to "ACita"), groups())
                    // With two tags it is in both.
                    else -> assertEquals(listOf("#calle" to "ACD", "#ordenador" to "BD", "Sin etiqueta" to "CitaMedidas"), groups())
                }
            }
            assertEquals(2, onAllNodesWithText("Elegir plantas para la terraza").fetchSemanticsNodes().size)
            // A group closes with a touch.
            touch("#calle")
            waitForIdle()
            onNodeWithText("Echar una carta").assertDoesNotExist()
            touch("#calle")
            // Doing it in one takes it out of both.
            onAllNodesWithText("Elegir plantas para la terraza").onFirst().performClick()
            waitForIdle()
            onNodeWithText("Elegir plantas para la terraza").assertDoesNotExist()
            // The filters go on working, and there are no groups for other tags.
            store.save(store.data.actions.getValue("A").let { it.copy(tags = it.tags + ("t2" to true)) })
            touch("Etiquetas")
            touch("calle")
            touch("Listo")
            waitForIdle()
            assertTrue(onAllNodesWithText("#calle").fetchSemanticsNodes().isNotEmpty())
            // It is only in the note of the action, not a title.
            onNodeWithText("#ordenador").assert(hasText("Echar una carta"))
            onNodeWithText("Echar una carta").assertExists()
        }
        // It stays for the next time, also when there is nothing left to group by.
        reopen()
        phone { touch("Siguientes"); onNodeWithText("Por etiqueta").assertExists() }
        db.write { listOf("t1", "t2").forEach { delete(store0().tags.getValue(it)) } }
        phone { touch("Siguientes"); onNodeWithText("Agrupar").assertExists() }
    }

    @Test fun reviewsFurtherAndFurtherApart() {
        sample()
        db.write { put(Action("kanji", "Repasar los kanji del tema 3", start, minutes = 15)) }
        fun next() = store.data.agenda.comesBack(store.data.actions.getValue("kanji"), store.today)
        fun march(day: Int) = LocalDate(2026, 3, day)
        phone {
            runOnIdle { nav.open(Route.EditRoutine("kanji")) }
            touch("Repasos, cada vez más separados")
            shot("reviews-usual")
            onNodeWithContentDescription("Quitar la espera de 60 días").performScrollTo().performClick()
            write("Añadir otra espera, en días", "21")
            onNodeWithText("hoy, mañana, sábado, martes", substring = true).assertExists()
            onNodeWithText("Guardar").performScrollTo().performClick()
        }
        val routine = db.snapshot.actions.getValue("kanji").routine.values.single()
        assertEquals(Cadence.AfterLast(30, Period.DAY, march(11), listOf(1, 2, 3, 7, 14, 21)), routine.cadence)
        phone {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Importante"))
            touch("Importante")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Repasar los kanji del tema 3"))
            touch("Repasar los kanji del tema 3")
            onNodeWithText("Repasar los kanji del tema 3, hecho. Próximo repaso: mañana").assertExists()
            assertEquals(march(12), next())
        }
        time = LocalDateTime(2026, 3, 12, 9, 0)
        phone {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Repasar los kanji del tema 3"))
            touch("Repasar los kanji del tema 3")
            assertEquals(march(14), next())
            runOnIdle { nav.open(Route.EditAction("kanji")) }
            onNodeWithText("Próximo repaso").assertExists()
            shot("reviews-action")
        }
        // Forgotten, so they are close together again.
        time = LocalDateTime(2026, 3, 14, 9, 0)
        phone {
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Repasar los kanji del tema 3"))
            hold("Repasar los kanji del tema 3")
            shot("reviews-options")
            touch("Hecho, y volver a empezar")
            waitForIdle()
            assertEquals(march(15), next())
            touch("Deshacer")
            waitForIdle()
            assertEquals(march(14), next())
            assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "kanji" })
            assertEquals(routine, store.data.actions.getValue("kanji").routine.values.single())
        }
    }

    @Test fun theNewScreensInBothLooks() {
        sample()
        withTags()
        db.write { put(Action("kanji", "Repasar los kanji del tema 3", start, minutes = 15, routine = mapOf(start to Routine(Cadence.AfterLast(60, Period.DAY, LocalDate(2026, 3, 11), listOf(1, 2, 3, 7, 14, 30)))))) }
        for (dark in listOf(false, true)) {
            val look = if (dark) "dark" else "light"
            for (by in Grouping.entries) phone(dark) {
                runOnIdle { store.groupBy(by); nav.open(Tab.NEXT) }
                waitForIdle()
                shot("next-by-${by.name.lowercase()}-$look")
            }
            phone(dark) {
                runOnIdle { nav.open(Route.EditRoutine("kanji")) }
                waitForIdle()
                shot("reviews-$look")
                onNodeWithText("Guardar").performScrollTo()
                shot("reviews-end-$look")
            }
            phone(dark) {
                runOnIdle { if ("IMPORTANT" !in store.openGroups) store.toggleGroup("IMPORTANT") }
                onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Repasar los kanji del tema 3"))
                hold("Repasar los kanji del tema 3")
                shot("reviews-options-$look")
            }
        }
        Language.isSpanish = false
        phone(fontScale = 1.8f) {
            runOnIdle { nav.open(Route.EditRoutine("kanji")) }
            waitForIdle()
            shot("reviews-large")
        }
    }

    @Test fun anyColourOfTheAppIsAsReadableAsTheUsualOne() {
        for (look in listOf(Look.LIGHT, Look.DARK, Look.BLACK)) for (accent in (0..359 step 5).map(::Accent) + Accent.GREY) {
            val c = colorsOf(look, look != Look.LIGHT, accent)
            for ((ink, behind) in listOf(
                c.primary to c.background, c.onPrimary to c.primary, c.onSecondaryContainer to c.secondaryContainer,
                c.onSurface to c.background, c.onSurfaceVariant to c.background, c.onSurfaceVariant to c.surfaceContainer, c.inverseOnSurface to c.inverseSurface,
            )) assertTrue(contrast(ink, behind) >= 4.5f, "$look $accent ${contrast(ink, behind)}")
        }
        // Electronic ink has no colours, whatever was chosen.
        assertEquals(Color.Black, colorsOf(Look.INK, false, Accent.RED).primary)
    }

    @Test fun theColourOfTheAppCanBeChosen() {
        sample()
        phone(dark = true) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Rosa").performScrollTo().performClick()
            runOnIdle { assertEquals("328", db.local("accent")) }
            onNodeWithContentDescription("Tono del color de la app").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(214f) }
            runOnIdle { assertEquals(Accent.BLUE to "214", store.accent to db.local("accent")) }
            onNodeWithText("Azul").performScrollTo().assertIsSelected()
            shot("accent-dark")
            runOnIdle { store.changeAccent(Accent.PURPLE) }
            runOnIdle { nav.open(Route.EditRoutine("Meditar")) }
            onNodeWithText("Meditar").assertExists()
            shot("accent-routine")
            onNodeWithText("Variantes").performScrollTo()
            onNodeWithText("Meditar").assertIsDisplayed()
        }
    }

    @Test fun aWidgetCanBeReadOverAnyWallpaper() {
        val pictures = listOf(Color.Black, Color.White, Color.Gray, Color(0xFF2060C0), Color(0xFFE0A030), Color(0xFF708090))
        val shades = listOf(0xFF205080, 0xFFB0D0F0, 0xFFF0F4FA, 0xFF101C28).map { Color(it) }
        for (picture in pictures) for (isDark in listOf(true, false)) for (background in WidgetBackground.entries) for (accent in WidgetAccent.entries) for (text in WidgetText.entries) {
            for (opacity in 0..100 step 10) for (isLight in listOf(null, true, false)) {
                val phone = PhoneColors(picture, isLight, shades[0], shades[1], shades[2], shades[3])
                val colors = WidgetLook(opacity = opacity, background = background, accent = accent, text = text).colors(isDark, phone)
                val case = "$picture $isDark $background $accent $text $opacity $isLight"
                // Any part of the picture can be behind, whatever its main colour.
                if (opacity < 60) assertNotNull(colors.halo, case)
                val behind = colors.halo ?: colors.background.compositeOver(picture)
                val least = if (text == WidgetText.AUTO || colors.halo != null) 4.5f else 3f
                assertTrue(contrast(colors.ink, behind) >= least, case)
                assertTrue(contrast(colors.quiet, behind) >= least, case)
                assertTrue(contrast(colors.accent, behind) >= 3f, case)
            }
        }
        // Without knowing anything of the wallpaper there are colours all the same.
        WidgetLook(background = WidgetBackground.WALLPAPER, accent = WidgetAccent.WALLPAPER, text = WidgetText.WALLPAPER).colors(true, PhoneColors())
        // A picture with a bit of everything has white letters, and one that is all light has them black.
        fun ink(isLight: Boolean) = WidgetLook(opacity = 0).colors(false, PhoneColors(Color.Gray, isLight)).ink
        assertEquals(Color.White to Color.Black, ink(false) to ink(true))
    }

    @Test fun eachWidgetHasItsOwnLook() {
        sample()
        val control = object : WidgetControl {
            override var looks by mutableStateOf(mapOf(7 to WidgetLook(), 9 to WidgetLook()))
            override fun change(id: Int, look: WidgetLook) { looks = looks + (id to look) }
            override val phoneColors = PhoneColors(Color(0xFF2A4B7C))
        }
        phone(platform = object : Platform.Bare() { override val widgets = control }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Aspecto del widget 2").performScrollTo().performClick()
            touch("Filas más juntas")
            onNodeWithText("Oscuro").performScrollTo().performClick()
            onNodeWithText("Blanco").performScrollTo().performClick()
            onAllNodesWithText("Naranja").onLast().performScrollTo().performClick()
            onNode(hasContentDescription("Opacidad del fondo")).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
            waitForIdle()
            shot("widget-look")
            assertEquals(WidgetLook(), control.looks[7])
            assertEquals(WidgetLook(opacity = 40, background = WidgetBackground.DARK, accent = WidgetAccent.ORANGE, text = WidgetText.WHITE, isTight = true), control.looks[9])
            assertEquals(listOf("ESSENTIAL", "IMPORTANT", "IMPROVEMENT", "WIDE"), store.widgetGroups().map { it.name })
        }
    }

    @Test fun eachLookShowsWhatBelongsTogether() {
        sample()
        db.write {
            put(Area("mente", "Mente", parent = "salud", order = 1.0))
            put(Goal("g", "Dormir mejor", start, "salud"))
        }
        for (look in listOf(Look.LIGHT, Look.DARK, Look.BLACK, Look.INK)) {
            for ((name, route) in listOf("today" to null, "place" to Route.ShowPlace("salud"), "settings" to Route.Settings, "features" to Route.SettingsOf(SettingsPart.FEATURES), "areas" to Tab.AREAS)) {
                phone(look = look) {
                    runOnIdle { if (route is Route) nav.open(route) else if (route is Tab) nav.open(route) }
                    waitForIdle()
                    shot("blocks-$name-$look")
                }
            }
        }
    }

    @Test fun theClosingsCanBeCopied() {
        sample()
        var copied = ""
        phone(platform = object : Platform.Bare() {
            override val keepsClosings = true
            override suspend fun closings() = listOf(Closing(0, "La app falló", "java.lang.IllegalStateException"))
            override fun copy(text: String) { copied = text }
        }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.ABOUT)) }
            onNodeWithText("Cierres inesperados").performScrollTo().performClick()
            onNodeWithText("La app falló").assertExists()
            shot("closings")
            touch("Copiar todo")
            runOnIdle { assertTrue("IllegalStateException" in copied) }
        }
    }

    @Test fun onlyWarnsWhenThePersonCanHelp() {
        val day = 86_400_000L
        fun warning(problem: Problem?, days: Int) = syncWarning(SyncView("x", lastSuccess = 0, problem = problem), days * day)
        assertNull(warning(null, 30))
        assertNull(warning(Problem.Offline, 1))
        assertNotNull(warning(Problem.Offline, 2))
        assertNotNull(warning(Problem.AccessDenied, 0))
        assertNotNull(syncWarning(SyncView(problem = Problem.ConnectionLost), 0))
    }


    private fun done(action: String, vararg days: Int) = days.forEach { d ->
        store.show(LocalDate(2026, 3, d))
        store.data.agenda.today(store.shownDay).pending.single { it.action.id == action }.let { store.complete(it) }
        store.show(store.today)
    }

    @Test fun theHistoryLeadsBackToEachDay() {
        sample()
        phone {
            runOnIdle {
                done("Leer", 3, 5, 9)
                done("Meditar", 4, 5, 10)
                done("Pagar", 10)
                nav.open(Tab.REVIEW)
            }
            touch("Estadísticas")
            waitForIdle()
            shot("stats")
            touchIcon("Periodo anterior")
            onNodeWithText("La semana anterior completa", substring = true).assertDoesNotExist()
            touch("Año")
            waitForIdle()
            shot("stats-year")
            onNodeWithText("Leer").performScrollTo().performClick()
            waitForIdle()
            shot("history")
            onNodeWithText("3 veces · 60 páginas").assertExists()
            touch("Jueves, 5 de marzo")
            onNodeWithText("Jueves, 5 de marzo").assertExists()
            openDone()
            onNodeWithText("Leer").assertIsOn()
        }
    }

    @Test fun theDateGoesToAnyEarlierDay() {
        sample()
        phone {
            touch("miércoles, 11 de marzo")
            shot("go-to-day")
            onNode(hasText(java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(java.sql.Date.valueOf("2026-03-04")), substring = true) and hasAnyAncestor(isDialog())).performClick()
            touch("Aceptar")
            onNodeWithText("Miércoles, 4 de marzo").assertExists()
        }
    }

    @Test fun settingsChangeWhatIsOffered() {
        sample()
        db.write { put(Goal("g", "Tocar la guitarra", start, "salud")) }
        phone {
            touch("Áreas")
            onNodeWithText("Tocar la guitarra").assertExists()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.FEATURES)) }
            onNodeWithText("Objetivos").performScrollTo().performClick()
            onNodeWithText("Tarea del día").performScrollTo().performClick()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Tinta electrónica").performScrollTo().performClick()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.PLANNING)) }
            onAllNodesWithText("Esencial").onFirst().performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("Sin falta")
            touch("Aceptar")
            waitForIdle()
            shot("settings-names")
            runOnIdle { nav.open(Tab.AREAS) }
            onNodeWithText("Tocar la guitarra").assertDoesNotExist()
            runOnIdle { nav.open(Tab.TODAY) }
            onNodeWithText("Sin falta").assertExists()
            onNodeWithText("Elegir la tarea del día").assertDoesNotExist()
            assertEquals(Look.INK, store.look)
        }
        assertEquals(1, db.snapshot.goals.size)
    }

    @Test fun theLanguageCanBeChosenAndFoundFromTheWrongOne() {
        val control = object : LanguageControl {
            override var chosen by mutableStateOf(LanguageChoice.SYSTEM)
            override fun choose(new: LanguageChoice) {
                chosen = new
                Language.isSpanish = new == LanguageChoice.SPANISH
            }
        }
        Language.isSpanish = false
        phone(platform = object : Platform.Bare() { override val language = control }) {
            runOnIdle { nav.open(Route.Settings) }
            touch("Look and language (Idioma)")
            onNodeWithText("Language (Idioma)").performScrollTo()
            onNodeWithText("Español").performScrollTo().performClick()
            onNodeWithText("Aspecto e idioma (Language)").assertExists()
            shot("settings-language")
            onNodeWithText("English").performScrollTo().performClick()
            onNodeWithText("Look and language (Idioma)").assertExists()
            assertEquals(LanguageChoice.ENGLISH, control.chosen)
        }
    }

    @Test fun stepsAndActionsCanBeMovedAndRenamed() {
        sample()
        db.write { for (i in 1..3) put(Action("t$i", "Tarea $i", start, place = "bano", order = i + 1.0)) }
        phone {
            runOnIdle { nav.open(Route.EditAction("Maleta")) }
            onNodeWithText("Cargador").performScrollTo()
            hold("Cargador")
            touch("Subir en la lista")
            waitForIdle()
            hold("Cargador")
            touch("Cambiar el nombre")
            onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Cargadores")
            touch("Aceptar")
            waitForIdle()
            assertEquals(listOf("Cargadores", "Ropa"), store.data.actions.getValue("Maleta").steps.values.sortedBy { it.order }.map { it.name })
            runOnIdle { ui().moveUp(store.data.actions.getValue("t3")) }
            runOnIdle { ui().moveUp(store.data.actions.getValue("t3")) }
            fun order() = store.data.actions.values.filter { it.place == "bano" }.sortedBy { it.order }.map { it.id }.filter { it.startsWith("t") }
            assertEquals(listOf("t3", "t1", "t2"), order())
        }
    }

    private fun ui() = Ui(store, nav, Platform.None, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))

    @Test fun aDayThatDoesNotFitIsSaidWhenGivingATime() {
        sample()
        db.write { put(db.snapshot.settings.copy(minutesPerDay = (1..7).associateWith { 60 })) }
        phone {
            runOnIdle { nav.open(Route.EditAction("Maleta")) }
            onNodeWithText("Con esta", substring = true).assertDoesNotExist()
            touch("Tiempo")
            onNode(hasSetTextAction() and hasText("Minutos")).performTextReplacement("30")
            touch("Aceptar")
            onNodeWithText("Con esta, el miércoles, 11 de marzo suma 1 h 25 min. Tu límite es 1 h.").assertExists()
        }
    }

    @Test fun theStartTakesAreasOfOnesOwn() {
        phone {
            write("Otra", "Plantas")
            touch("Trabajo")
            shot("start-own")
            touch("Empezar")
            waitForIdle()
            assertEquals(listOf("Salud", "Hogar", "Familia y amigos", "Plantas"), store.data.areas.values.sortedBy { it.order }.map { it.name })
        }
    }

    @Test fun oneLimitForEveryDayOrOneForEach() {
        sample()
        phone {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.PLANNING)) }
            fun limit(row: String, minutes: String) {
                onNodeWithText(row).performScrollTo().performClick()
                // More than an hour can be written as minutes too.
                onNode(hasSetTextAction() and hasText("Horas")).performTextReplacement("")
                onNode(hasSetTextAction() and hasText("Minutos")).performTextReplacement(minutes)
                touch("Aceptar")
                waitForIdle()
            }
            limit("Todos los días", "120")
            onNodeWithText("Cada día por separado").performScrollTo().performClick()
            limit("Sábado", "240")
            onNodeWithText("Según el día").assertExists()
            assertEquals(listOf(120, 120, 120, 120, 120, 240, 120), (1..7).map { store.data.settings.minutesPerDay[it] })
            limit("Todos los días", "")
            assertEquals(emptyMap(), store.data.settings.minutesPerDay)
        }
    }

    @Test fun theCandidatesOfTheWeekAreOfferedFirst() {
        sample()
        time = LocalDateTime(2026, 3, 15, 19, 0)
        phone {
            runOnIdle {
                nav.open(Route.WeeklyReview)
                store.goToReviewStep(Horizon.WEEK, 7)
            }
            onNodeWithText("Elegir candidatas").performScrollTo().performClick()
            onNodeWithText("Tomar medidas").performClick()
            shot("candidates")
            touch("Listo")
            onNodeWithText("Tomar medidas").assertExists()
            touch("Terminar")
            waitForIdle()
        }
        time = LocalDateTime(2026, 3, 16, 9, 0)
        phone {
            touch("Elegir la tarea del día")
            val tops = listOf("Tomar medidas", "Pedir cita en la peluquería").map { onNode(hasText(it) and hasAnyAncestor(isDialog())).fetchSemanticsNode().boundsInRoot.top }
            assertTrue(tops[0] < tops[1])
        }
    }

    @Test fun electronicInk() {
        sample()
        phone(look = Look.INK) {
            touch("Meditar")
            shot("ink")
            touch("Siguientes")
            shot("ink-next")
        }
    }

    @Test fun theNewScreensWithLargeText() {
        sample()
        phone(fontScale = 1.8f) {
            runOnIdle {
                done("Leer", 3, 5, 9)
                done("Meditar", 4, 5, 10)
                nav.open(Route.Stats)
            }
            waitForIdle()
            shot("large-stats")
            runOnIdle { nav.open(Route.History("Leer")) }
            waitForIdle()
            shot("large-history")
            runOnIdle { nav.open(Route.Upcoming) }
            waitForIdle()
            shot("large-upcoming")
            runOnIdle { nav.open(Tab.TODAY) }
            touchIcon("Más opciones")
            touch("Descansar hasta…")
            shot("large-rest")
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

    /** Touches anything anywhere, as a small child would. Nothing may break, and everything has to be saved. */
    @Test fun touchingAtRandomBreaksNothing() {
        sample()
        val seed = System.getProperty("seed")?.toLong() ?: 1L
        val random = Random(seed)
        val trail = ArrayDeque<String>()
        phone {
            runOnIdle { store.save(store.data.settings.copy(attributes = true, coins = true, penalties = true)) }
            repeat(System.getProperty("touches")?.toInt() ?: 150) {
                val all = onAllNodes(hasClickAction() and isEnabled())
                val fields = onAllNodes(hasSetTextAction())
                val nodes = all.fetchSemanticsNodes()
                val written = fields.fetchSemanticsNodes()
                try {
                    if (written.isNotEmpty() && random.nextInt(4) == 0) {
                        val text = listOf("Algo", "12", "", "Una línea\nOtra", "0", "-3", "99999999999", "ñ/\\\"'😀").random(random)
                        trail += "write $text"
                        fields[random.nextInt(written.size)].performTextReplacement(text)
                    } else if (nodes.isNotEmpty()) {
                        val n = random.nextInt(nodes.size)
                        trail += "touch ${nodes[n].config.joinToString { (key, value) -> if (key.name in setOf("Text", "ContentDescription")) "$value" else "" }.replace(", ", "")}"
                        all[n].performSemanticsAction(SemanticsActions.OnClick)
                    }
                    waitForIdle()
                } catch (e: Throwable) {
                    throw AssertionError("Seed $seed, after:\n${trail.takeLast(15).joinToString("\n")}", e)
                }
            }
            println("Touched at random: ${trail.toSet().size} different things")
            assertFalse(store.hasFailed, "Something could not be saved after:\n${trail.takeLast(15).joinToString("\n")}")
        }
        if (System.getProperty("touches") != null) println(trail.toSet().joinToString("\n"))
        val before = db.snapshot
        reopen()
        for (kind in Kinds.all) assertEquals(before.all(kind), db.snapshot.all(kind))
        assertEquals(before.records.all.toSet(), db.snapshot.records.all.toSet())
    }
}
