// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Cadence
import gtd.core.DayChoice
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Horizon
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Measure
import gtd.core.Milestone
import gtd.core.Period
import gtd.core.Plan
import gtd.core.Prize
import gtd.core.Rest
import gtd.core.RestChoice
import gtd.core.Routine
import gtd.core.Settings
import gtd.core.Step
import gtd.core.Tag
import gtd.core.VariantRule
import gtd.core.Variants
import gtd.core.at
import gtd.core.measureOf
import gtd.core.taskByOrder
import gtd.core.withMeasure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.datetime.plus

/** Noting, planning and doing: from the inbox to each day and the review of the week. */
@OptIn(ExperimentalTestApi::class)
class TodayTest : PhoneTest() {
    /** Opens the app on Wednesday 11, when what ended on Tuesday is asked about. */
    private fun asking(until: LocalDate = LocalDate(2026, 3, 9)) = db.write { put(Settings(asksUnmarked = true, askedUntil = until)) }

    @Test fun whatWasNotMarkedIsAskedOnTheNextDay() {
        sample()
        asking()
        phone {
            onNodeWithText("¿Hiciste algo de esto?").assertExists()
            onNodeWithText("Ayer").assertExists()
            onNodeWithText("Bebidas azucaradas").assertDoesNotExist()
            onNodeWithText("sigue en Hoy").assertExists()
            shot("unmarked")
            touch("Meditar")
            touch("Caligrafía")
            // It stays in its place, to take it back.
            onNodeWithText("Caligrafía").assertIsOn().performClick().assertIsOff()
            onNodeWithText("Meditar").assertIsOn()
            shot("unmarked-done")
            touch("Listo")
            onNodeWithText("Nada más por hoy").assertDoesNotExist()
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
            // What was done yesterday is still to be done today.
            onNodeWithText("Meditar").assertIsOff()
            runOnIdle {
                assertEquals(listOf("Meditar"), store.data.agenda.today(LocalDate(2026, 3, 10)).done.map { it.action.name })
                assertEquals(LocalDate(2026, 3, 10), store.data.settings.askedUntil)
                assertFalse(store.hasToAsk())
            }
        }
        // It is not asked again until the day after.
        phone { onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist() }
        // Before four it is still the same day.
        time = LocalDateTime(2026, 3, 12, 3, 0)
        phone { onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist() }
        time = LocalDateTime(2026, 3, 12, 9, 0)
        phone { onNodeWithText("¿Hiciste algo de esto?").assertExists() }
    }

    @Test fun nothingIsAskedUnlessThePersonWants() {
        sample()
        phone {
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.FEATURES)) }
            onNodeWithText("Preguntar por lo que quedó sin marcar").performScrollTo().performClick()
            shot("unmarked-setting")
            runOnIdle {
                assertTrue(store.data.settings.asksUnmarked)
                nav.back()
            }
            // It begins with today, so nothing of the past is asked now.
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
            time = LocalDateTime(2026, 3, 12, 9, 0)
            runOnIdle { store.refreshDay() }
            onNodeWithText("¿Hiciste algo de esto?").assertExists()
            // Going back is an answer too.
            runOnIdle { nav.back() }
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
            runOnIdle { assertEquals(LocalDate(2026, 3, 11), store.data.settings.askedUntil) }
        }
    }

    @Test fun whoComesToWriteIsNotAsked() {
        sample()
        asking()
        phone {
            // Another device asked in the meantime.
            touch("Listo")
            runOnIdle { asking() }
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
        }
        phone {
            runOnIdle { nav.back(); nav.open(Tab.NEXT); asking() }
            onNodeWithText("¿Hiciste algo de esto?").assertDoesNotExist()
        }
    }

    @Test fun afterDaysAwayOnlyTheLatestIsOpen() {
        sample()
        asking(LocalDate(2026, 2, 1))
        phone {
            onAllNodesWithText("Meditar").assertCountEquals(1)
            onNodeWithText("Lunes, 9 de marzo").assertExists()
            onNodeWithText("Martes, 3 de marzo").assertDoesNotExist()
            // On Sunday the week of what can be done on any day ended, so it asks which one.
            onNodeWithText("Domingo, 8 de marzo").performScrollTo().performClick()
            onNodeWithText("Limpiar el horno").performScrollTo().performClick()
            shot("unmarked-which-day")
            onNode(hasText("Viernes, 6 de marzo") and hasAnyAncestor(isDialog())).performClick()
            onNodeWithText("Limpiar el horno").assertIsOn()
            runOnIdle { assertEquals(LocalDate(2026, 3, 6), store.data.records.of("Limpiar").single().day) }
            onNodeWithText("Limpiar el horno").performClick().assertIsOff()
            shot("unmarked-days")
        }
    }

    @Test fun askingAlsoNotesTheValuesAndKeepsTheStepsOfToday() {
        db.write {
            put(daily("Correr", Importance.ESSENTIAL).withMeasure("m", measureOf("Energía", 1.0)))
            put(daily("Maletín", Importance.ESSENTIAL) { copy(steps = mapOf("1" to Step("Papeles", done = true, occasion = LocalDate(2026, 3, 11)), "2" to Step("Llaves", 1.0))) })
        }
        asking()
        phone {
            touch("Correr")
            onNodeWithContentDescription("Energía: 4").performClick()
            touch("Hecho")
            onNodeWithText("Correr").assertIsOn()
            touch("Maletín")
            runOnIdle {
                val yesterday = store.data.agenda.today(LocalDate(2026, 3, 10))
                assertEquals(mapOf("m" to 4.0), yesterday.done.first { it.action.id == "Correr" }.measures)
                assertEquals(2, yesterday.done.size)
                assertTrue(store.data.actions.getValue("Maletín").steps.getValue("1").done)
            }
        }
    }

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

    @Test fun whatIsDoneGoesInTheOrderOfTheMarks() {
        sample()
        db.write { put(daily("Noche", Importance.IMPORTANT) { copy(measures = mapOf("e" to Measure("Energía"))) }) }
        fun at(hour: Int, minute: Int) {
            millis = LocalDateTime(2026, 3, 11, hour, minute).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
        }
        phone {
            fun done() = store.data.agenda.today(store.today).done.map { it.action.id }
            // The least important one first, and the essential one last.
            at(9, 5)
            runOnIdle { done("Caligrafía", 11) }
            at(15, 30)
            runOnIdle { done("Noche", 11) }
            at(21, 40)
            runOnIdle { done("Meditar", 11) }
            // Noting something later moves nothing.
            at(22, 15)
            runOnIdle { store.note(store.data.agenda.today(store.today).done[1], mapOf("e" to 4.0), "") }
            runOnIdle {
                assertEquals(listOf("Caligrafía", "Noche", "Meditar"), done())
                assertEquals(done(), store.widgetGroups().single { it.name == WidgetGroup.DONE }.rows.map { it.actionId })
            }
            // What is corrected afterwards says no time, because it would be that of another day.
            runOnIdle { done("Leer", 10) }
            openDone()
            onNodeWithText("9:05").assertExists()
            onNodeWithText("15:30 · Energía 4").performScrollTo()
            onNodeWithText("21:40").performScrollTo()
            shot("done-in-order")
            touchIcon("Día anterior")
            waitForIdle()
            onNodeWithText("Leer").performScrollTo().assertIsOn()
            onNodeWithText("22:15", substring = true).assertDoesNotExist()
        }
        reopen()
        assertEquals(listOf("Caligrafía", "Noche", "Meditar"), db.snapshot.agenda.today(LocalDate(2026, 3, 11)).done.map { it.action.id })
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
            touch("En pausa")
            onNodeWithText("Importante").assertExists()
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
            // Looking decides nothing, and only what is touched is clarified.
            onNodeWithText("Aprender a hacer pan").assertExists()
            touch("Comprar un filtro para la cafetera")
            touch("Una acción")
            touch("Aprender a hacer pan")
            shot("clarify")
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

    @Test fun whatIsNotedWithADateIsInTodayAndInTheInbox() {
        sample()
        db.write { store0().captures.values.forEach { delete(it) } }
        phone {
            runOnIdle {
                for (name in listOf("Llamar", "Comprar pan", "Regar", "Barrer", "Nada")) store.capture(name, due = store.today)
                assertEquals(5, store.waiting)
            }
            fun id(name: String) = store.data.actions.values.single { it.name == name }.id
            // Done in Today, there is nothing left to decide.
            touch("Importante")
            onNodeWithText("Barrer").performScrollTo()
            touch("Barrer")
            waitForIdle()
            assertEquals(listOf("Barrer"), store.data.agenda.today(store.today).done.map { it.action.name })
            assertEquals(4, store.waiting)
            touch("Siguientes")
            touch("Bandeja")
            shot("inbox-dated")
            touch("Comprar pan")
            shot("clarify-dated")
            touch("Está bien así")
            waitForIdle()
            assertEquals(3, store.waiting)
            touch("Llamar")
            touch("Darle un sitio o más detalles")
            waitForIdle()
            onNodeWithText("Está bien así").assertDoesNotExist()
            touchIcon("Volver")
            touch("Nada")
            touch("Tirar")
            waitForIdle()
            assertEquals(1, store.waiting)
            // Giving it a place, wherever it is done, is also an answer.
            runOnIdle {
                store.save(gtd.core.Area("casa", "Casa"))
                store.move(listOf(store.data.actions.getValue(id("Regar"))), "casa")
                assertEquals(0, store.waiting)
                val names = store.data.agenda.today(store.today).pending.map { it.action.name }
                for (name in listOf("Llamar", "Comprar pan", "Regar")) assertEquals(1, names.count { it == name }, name)
            }
        }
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

    @Test fun whatTheWidgetCompletesCanBeTakenBack() {
        fun every(cadence: Cadence) = mapOf(start to Routine(cadence))
        db.write {
            put(Action("once", "Llamar", start, due = start))
            put(Action("task", "Escribir el informe", start))
            put(Action("mark", "Tarea diaria", start, routine = every(Cadence.Every(1, Period.DAY, start))))
            put(Action("daily", "Meditar", start, routine = every(Cadence.Every(1, Period.DAY, start)), steps = mapOf("s" to Step("Sentarse", done = true, occasion = LocalDate(2026, 3, 11)))))
            put(Action("quota", "Correr", start, routine = every(Cadence.Quota(3, Period.WEEK))))
            put(Action("review", "Repasar", start, routine = every(Cadence.AfterLast(30, Period.DAY, start, listOf(1, 2, 3)))))
            put(Settings(taskRoutine = "mark"))
        }
        store = AppStore(db) { time }
        // One of the three times was done the day before, and has to stay.
        time = LocalDateTime(2026, 3, 10, 9, 0)
        store.refreshDay()
        store.touchWidgetRow("quota", wasDone = false)
        time = LocalDateTime(2026, 3, 11, 9, 0)
        store.refreshDay()
        store.chooseTaskOfTheDay(store.data.actions.getValue("task"))
        fun all() = Triple(store.widgetGroups(), store.data.agenda.today(store.today), store.data.agenda.today(store.today.plus(1, DateTimeUnit.DAY)))
        for (id in listOf("once", "task", "daily", "quota", "review")) {
            val before = all()
            val done = assertNotNull(store.completeInWidget(id, emptyList()), id)
            assertNotEquals(before, all(), id)
            done.undo()
            assertEquals(before, all(), id)
        }
        // A second touch on something old does nothing.
        assertNotNull(store.completeInWidget("once", emptyList()))
        assertNull(store.completeInWidget("once", emptyList()))
    }

    @Test fun theWidgetAsksForWhatIsNoted() {
        db.write {
            put(daily("Correr", Importance.ESSENTIAL).withMeasure("energy", measureOf("Energía", 0.0)))
            put(daily("Leer", Importance.ESSENTIAL))
        }
        store = AppStore(db) { time }
        var held = emptyList<WidgetHeld>()
        fun row() = store.widgetGroups(held).flatMap { it.rows }.single { it.actionId == "Correr" }
        fun done() = store.data.agenda.today(store.today).done.filter { it.action.id == "Correr" }
        assertEquals(mapOf("Correr" to true, "Leer" to false), store.widgetRows().associate { it.actionId to it.asks })

        runSkikoComposeUiTest {
            var noting by mutableStateOf<Noting?>(null)
            fun ask() = runOnIdle { noting = store.notingInWidget("Correr") { measures, note -> held = held + store.completeInWidget("Correr", held, measures, note)!! } }
            setContent { AppTheme(Look.LIGHT, store.accent) { noting?.let { NotingInWidget(it) { noting = null } } } }
            // Leaving it does nothing.
            ask()
            touch("Cancelar")
            waitForIdle()
            assertFalse(row().isDone)
            assertTrue(done().isEmpty())

            ask()
            touchIcon("Energía: 4")
            touch("Hecho")
            waitForIdle()
            assertEquals(mapOf("energy" to 4.0), done().single().measures)
            // While it stays in its place, a touch only takes it back.
            assertTrue(row().run { isDone && !asks })
            held.single().undo()
            held = emptyList()
            assertTrue(done().isEmpty() && row().run { !isDone && asks })

            // Not without answering, and afterwards it can be changed or taken back.
            ask()
            onNodeWithText("Hecho").assertIsNotEnabled()
            touchIcon("Energía: 3")
            touch("Hecho")
            waitForIdle()
            held = emptyList()
            assertEquals(mapOf("energy" to 3.0), done().single().measures)
            assertTrue(row().run { isDone && asks })
            ask()
            touchIcon("Energía: 2")
            touch("Guardar")
            waitForIdle()
            assertEquals(mapOf("energy" to 2.0), done().single().measures)
            ask()
            touch("Quitar de hechas")
            waitForIdle()
            assertTrue(done().isEmpty())
            // The widget showed something that is no longer there.
            runOnIdle { store.delete(store.data.actions.getValue("Correr")) }
            assertNull(store.notingInWidget("Correr") { _, _ -> })
        }
    }

    @Test fun touchingAReminderAsksBeforeCompleting() {
        db.write { put(daily("Meditar", Importance.ESSENTIAL)) }
        store = AppStore(db) { time }
        var opened = 0
        var noting by mutableStateOf<Noting?>(null)
        runSkikoComposeUiTest(Size(824f, 1784f), Density(2f)) {
            fun ask() = runOnIdle { noting = store.notingFor(store.today, "Meditar", { opened++ }) { measures, note -> store.completeFor(store.today, "Meditar", measures, note) } }
            setContent { AppTheme(Look.LIGHT, store.accent) { noting?.let { NotingInWidget(it) { noting = null } } } }
            ask()
            waitForIdle()
            shot("reminder")
            touch("Ver la tarea")
            waitForIdle()
            assertEquals(1 to null, opened to noting)
            assertTrue(store.data.agenda.today(store.today).done.isEmpty())
            ask()
            touch("Hecho")
            waitForIdle()
            assertEquals("Meditar", store.data.agenda.today(store.today).done.single().action.id)
            assertNull(store.notingFor(store.today, "Meditar", {}) { _, _ -> })
        }
    }

    @Test fun whatTheWidgetCompletesStaysAMomentWhereItWas() {
        db.write {
            for ((i, name) in listOf("a", "b", "c").withIndex()) put(daily(name, Importance.ESSENTIAL) { copy(order = i.toDouble()) })
            put(daily("d", Importance.IMPORTANT))
        }
        store = AppStore(db) { time }
        var held = emptyList<WidgetHeld>()
        fun shown() = store.widgetGroups(held).map { group -> group.name to group.rows.joinToString("") { if (it.isDone) it.title.uppercase() else it.title } }
        fun touch(id: String) { held = held + store.completeInWidget(id, held)!! }
        assertEquals(listOf("ESSENTIAL" to "abc", "IMPORTANT" to "d"), shown())
        touch("b")
        assertEquals(listOf("ESSENTIAL" to "aBc", "IMPORTANT" to "d"), shown())
        // It is already saved, whatever happens to the widget.
        assertEquals(listOf("b"), store.data.agenda.today(store.today).done.map { it.action.id })
        touch("a")
        touch("d")
        assertEquals(listOf("ESSENTIAL" to "ABc", "IMPORTANT" to "D"), shown())
        // Those that go do not move the rest.
        held = held.drop(1)
        assertEquals(listOf("ESSENTIAL" to "Ac", "IMPORTANT" to "D", "DONE" to "B"), shown())
        held.last().undo()
        held = held.dropLast(1)
        assertEquals(listOf("ESSENTIAL" to "Ac", "IMPORTANT" to "d", "DONE" to "B"), shown())
        held = emptyList()
        assertEquals(listOf("ESSENTIAL" to "c", "IMPORTANT" to "d", "DONE" to "AB"), shown().map { (name, rows) -> name to rows.toList().sorted().joinToString("") })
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
            touch("Elegir cuándo vuelves")
            pickDay(16)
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
                assertEquals(null, store.resting)
                assertEquals(5, missed())
            }
        }
    }

    /** In the calendar, whose days are said in the language of the computer. */
    private fun ComposeUiTest.pickDay(day: Int) {
        val isDay = SemanticsMatcher("is the day $day") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("\\b$day\\b") in it.text }
        }
        onNode(isDay and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
        onNode(hasText("Aceptar") and isEnabled()).performClick()
        waitForIdle()
    }

    /** Exercise is essential, but it can only be done at home. */
    @Test fun aReasonRemembersWhatItPauses() {
        sample()
        db.write {
            put(Tag("c", "en casa"))
            put(store0().actions.getValue("Ejercicio de fuerza").copy(tags = mapOf("c" to true)))
        }
        val back = LocalDate(2026, 3, 16)
        phone {
            fun pending() = store.data.agenda.today(store.today).pending.map { it.action.id }.toSet()
            touchIcon("Más opciones")
            touch("Descansar hasta…")
            touch("Motivo")
            touch("Vacaciones")
            touch("Y también")
            shot("rest-also")
            touch("#en casa")
            touch("Listo")
            onNodeWithText("#en casa").assertExists()
            shot("rest-chosen")
            touch("Elegir cuándo vuelves")
            pickDay(16)
            onNodeWithText("Solo lo esencial, menos #en casa hasta el lunes, 16 de marzo · Vacaciones").assertExists()
            shot("resting-chosen")
            runOnIdle {
                assertEquals(setOf("Meditar", "Pagar"), pending())
                assertEquals(RestChoice(Rest.ONLY_ESSENTIAL, setOf("c")), store.resting?.choice)
            }
            // Changing it keeps its days, and what is not saved changes nothing.
            touch("Cambiar el descanso")
            onNodeWithText("Vuelves").assertExists()
            touch("Se pausa")
            touch("Solo lo que elijas")
            shot("rest-change")
            touch("Guardar")
            runOnIdle {
                assertEquals(Resting(RestChoice(Rest.CHOSEN, setOf("c")), store.today, back, "Vacaciones"), store.resting)
                assertEquals(6, pending().size)
            }
            touch("Volver ya")
            runOnIdle { assertEquals(7, pending().size) }
            // Although that rest lasted nothing, the next one begins like it.
            touchIcon("Más opciones")
            touch("Descansar hasta…")
            touch("Motivo")
            onNodeWithText("En pausa: #en casa").assertExists()
            touch("Vacaciones")
            onNodeWithText("Solo lo que elijas").assertExists()
            touch("Se pausa")
            touch("Todo")
            onNodeWithText("Y también").assertDoesNotExist()
            touch("Cancelar")
            runOnIdle { assertEquals(null, store.resting) }
        }
    }

    @Test fun aRestCanEndBeforeOrBeginLaterThanItWasSaid() {
        phone {
            runOnIdle {
                store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 9), LocalDate(2026, 3, 4), "Viaje")
                store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 20), LocalDate(2026, 3, 9), "Gripe")
                val undo = store.rest(Rest.ONLY_ESSENTIAL, LocalDate(2026, 3, 13), LocalDate(2026, 3, 10), "Gripe", instead = store.resting)
                val rests = store.data.settings.rests
                assertEquals(
                    listOf(Rest.EVERYTHING, Rest.NONE, Rest.ONLY_ESSENTIAL, Rest.ONLY_ESSENTIAL, Rest.NONE, Rest.NONE),
                    listOf(8, 9, 10, 12, 13, 19).map { rests.at(LocalDate(2026, 3, it)) },
                )
                undo()
                assertEquals(LocalDate(2026, 3, 9) to LocalDate(2026, 3, 20), store.resting?.let { it.from to it.back })
            }
        }
    }

    @Test fun whatIsPausedCanBeDone() {
        sample()
        phone {
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16), reason = "Vacaciones") }
            onNodeWithText("Nada más por hoy").assertExists()
            onNodeWithText("Meditar").assertDoesNotExist()
            shot("paused-closed")
            touch("En pausa")
            shot("paused")
            touch("Meditar")
            onNodeWithText("Meditar, hecho").assertExists()
            onNodeWithText("Meditar").assertDoesNotExist()
            val list = onNode(hasScrollToNodeAction())
            list.performScrollToNode(hasText("Hechas"))
            // The notice that offers to undo is on top of it.
            runOnIdle { store.toggleGroup("DONE") }
            list.performScrollToNode(hasText("Meditar"))
            onNodeWithText("Meditar").assertIsOn().performClick()
            // It is now above what is on the screen.
            list.performScrollToNode(hasText("Esencial"))
            onNodeWithText("Meditar").assertIsOff()
            // Nothing has to be postponed, but it can be done in another way.
            hold("Ejercicio de fuerza · piernas")
            onNodeWithText("Esta vez no").assertDoesNotExist()
            onNodeWithText("Elegir como tarea del día").assertExists()
            shot("paused-options")
            touch("Hacer «brazos»")
            runOnIdle {
                assertEquals(listOf("brazos"), store.data.agenda.today(store.today).done.map { it.variant })
                // A reminder that was there still works.
                store.completeFor(store.today, "Leer")
                assertEquals(setOf("Ejercicio de fuerza", "Leer"), store.data.agenda.today(store.today).done.mapTo(HashSet()) { it.action.id })
                nav.open(Tab.NEXT)
            }
            onNodeWithText("Lo que hay aquí está en pausa").assertExists()
            touch("En pausa")
            shot("paused-next")
            touch("Pedir cita en la peluquería")
            runOnIdle { assertFalse(Agenda.isOpen(store.data.actions.getValue("Cita"), store.data.records)) }
        }
    }

    @Test fun aRepetitionIsNotLostWithoutAsking() {
        sample()
        phone {
            val before = store.data.actions.getValue("Leer")
            runOnIdle { nav.open(Route.EditRoutine("Leer")) }
            touchIcon("Volver")
            runOnIdle { assertEquals(null, nav.route); nav.open(Route.EditRoutine("Leer")) }
            touch("Varias veces por semana o mes")
            touchIcon("Volver")
            onNodeWithText("Los cambios no se han guardado").assertExists()
            shot("routine-leaving")
            touch("Seguir aquí")
            touchIcon("Volver")
            touch("Salir sin guardar")
            runOnIdle {
                assertEquals(null to before, nav.route to store.data.actions.getValue("Leer"))
                nav.open(Route.EditRoutine("Leer"))
            }
            touch("Varias veces por semana o mes")
            onNodeWithText("Guardar").performScrollTo().performClick()
            runOnIdle {
                assertEquals(null, nav.route)
                assertTrue(store.data.actions.getValue("Leer") != before)
            }
        }
    }

    @Test fun theTaskOfTheDayCanBeChosenWhileResting() {
        sample()
        phone {
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16)) }
            shot("paused-no-task")
            touch("Elegir la tarea del día")
            shot("paused-choosing")
            touch("Pedir cita en la peluquería")
            onNodeWithText("He avanzado").assertExists()
            shot("paused-task")
            runOnIdle { assertEquals(listOf("Cita"), store.data.agenda.today(store.today).pending.map { it.action.id }) }
            hold("Pedir cita en la peluquería")
            touch("Quitar como tarea del día")
            onNodeWithText("Elegir la tarea del día").assertExists()
            runOnIdle { assertEquals(0, store.data.agenda.today(store.today).pending.size) }
        }
    }

    @Test fun whatIsPausedIsWhereItWasBefore() {
        sample()
        db.write { put(store0().actions.getValue("Medidas").copy(importance = Importance.ESSENTIAL)) }
        phone {
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16)) }
            touch("En pausa")
            shot("paused-groups")
            // The same groups as in Today without resting, all open and in the same order.
            fun top(text: String) = onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
            val seen = listOf("Esencial", "Pagar el recibo del agua", "Meditar", "Importante", "Leer")
            val places = seen.map(::top)
            assertEquals(places.sorted(), places)
            touch("Importante")
            onNodeWithText("Leer").assertDoesNotExist()
            onNodeWithText("Meditar").assertExists()
            touch("Importante")
            onNodeWithText("Leer").performClick()
            runOnIdle {
                assertEquals(listOf("Leer"), store.data.agenda.today(store.today).done.map { it.action.id })
                store.groupBy(Grouping.IMPORTANCE)
                nav.open(Tab.NEXT)
            }
            touch("En pausa")
            shot("paused-next-groups")
            onNodeWithText("Tomar medidas").assertExists()
            touch("Esencial")
            onNodeWithText("Tomar medidas").assertDoesNotExist()
            onNodeWithText("Pedir cita en la peluquería").assertExists()
        }
    }

    @Test fun theWidgetHasWhatIsPausedAboveWhatIsDone() {
        sample()
        store = AppStore(db) { time }
        store.completeFor(store.today, "Caligrafía")
        val groups = store.widgetGroups().dropLast(1)
        val before = groups.flatMap { it.rows }.map { it.title }
        store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16))
        fun shown(held: List<WidgetHeld> = emptyList()) = store.widgetGroups(held)
        assertEquals(listOf("En pausa", "Hechas"), shown().map { it.title })
        assertEquals(before, shown().first().rows.map { it.title })
        assertTrue(shown().none { it.isAsked })
        // Under the same titles as without resting, which what is not paused does not need.
        fun parts(held: List<WidgetHeld> = emptyList()) = shown(held).first().parts.map { (part, rows) -> part to rows.map { it.title } }
        val usual = groups.map { group -> group.title to group.rows.map { it.title } }
        assertTrue(usual.size > 1)
        assertEquals<List<Pair<String?, List<String>>>>(usual, parts())
        assertEquals(setOf(null), (groups + shown().last()).flatMap { it.parts.keys }.toSet())
        // It stays there for a moment, marked, as anything else in the widget.
        val held = assertNotNull(store.completeInWidget("Meditar", emptyList()))
        assertEquals<List<Pair<String?, List<String>>>>(usual, parts(listOf(held)))
        assertEquals(listOf("Meditar"), shown(listOf(held)).first().rows.filter { it.isDone }.map { it.title })
        assertEquals(before - "Meditar", shown().first().rows.map { it.title })
        held.undo()
        assertEquals(before, shown().first().rows.map { it.title })
    }

    @Test fun whatIsPausedBeginsClosedInWidgetsThatWereThereBefore() {
        val (paused, important) = listOf(WidgetGroup.PAUSED, "IMPORTANT").map { WidgetGroup(it, it, emptyList()) }
        val old = Json.decodeFromString<WidgetLook>("""{"groups":false,"closed":["IMPORTANT"]}""")
        assertEquals(false to true, old.isOpen(paused) to old.isOpen(important))
        assertTrue(old.folding(WidgetGroup.PAUSED).isOpen(paused))
        assertEquals(old, old.folding(WidgetGroup.PAUSED).folding(WidgetGroup.PAUSED))
        assertFalse(old.copy(groups = true).isOpen(important))
        assertTrue(old.copy(groups = true).folding("IMPORTANT").isOpen(important))
    }

    @Test fun theRoutineOfTheTaskIsDoneAlsoWhileResting() {
        sample()
        phone {
            runOnIdle {
                store.save(store.data.settings.copy(taskRoutine = "Leer"))
                store.chooseTaskOfTheDay(store.data.actions.getValue("Cita"))
                store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16))
                val task = store.data.agenda.today(store.today).toDo("Cita")!!
                val undo = store.complete(task)
                assertEquals(setOf("Cita", "Leer"), store.data.agenda.today(store.today).done.mapTo(HashSet()) { it.action.id })
                undo()
                assertEquals(0, store.data.agenda.today(store.today).done.size)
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
            touch("Guardar")
            write("Añadir algo que anotar", "Pasos")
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
            onNodeWithText("Hecho").assertIsNotEnabled()
            onNode(hasText("Pasos, de 0 a 30000") and hasSetTextAction()).performTextReplacement("8000")
            onNode(hasText("Nota") and hasSetTextAction()).performTextInput("He dormido bien")
            shot("noting")
            touch("Hecho")
            val (energy, steps) = store.data.actions["Mañana"]!!.measuresAsked.map { it.first }
            runOnIdle {
                val mark = marks("Mañana").single()
                assertEquals(mapOf(energy to 4.0, steps to 8000.0), mark.measures)
                assertEquals("He dormido bien", mark.note)
            }

            // What was noted can be changed afterwards, or taken back.
            touch("Hechas")
            onNodeWithText("Energía 4 · Pasos 8000").assertExists()
            onNodeWithText("He dormido bien").assertExists()
            shot("noted")
            touch("Mañana")
            touchIcon("Energía: 2")
            touch("Guardar")
            onNodeWithText("Deshacer").assertDoesNotExist()
            runOnIdle { assertEquals(mapOf(energy to 2.0, steps to 8000.0), marks("Mañana").single().measures) }
            // With another scale since then, the note can still be changed, and the value stays.
            runOnIdle { store.data.actions["Mañana"]!!.let { store.save(it.copy(measures = it.measures.mapValues { (_, m) -> m.copy(from = 3, to = 9) })) } }
            touch("Mañana")
            onNodeWithText("Guardar").assertIsEnabled()
            touch("Guardar")
            runOnIdle { assertEquals(mapOf(energy to 2.0, steps to 8000.0), marks("Mañana").single().measures) }
            runOnIdle { store.data.actions["Mañana"]!!.let { store.save(it.copy(measures = it.measures.mapValues { (_, m) -> m.copy(from = 1, to = 5) })) } }
            runOnIdle { nav.open(Route.History("Mañana")) }
            onNodeWithText("Energía, media de 28 días").assertExists()
            onNodeWithText("Energía 2 · Pasos 8000 · He dormido bien").assertExists()
            shot("noted-history")

            // What is no longer asked for keeps its name in what was noted.
            runOnIdle { nav.open(Route.EditAction("Mañana")) }
            onNodeWithText("Energía").performScrollTo().performClick()
            touch("Dejar de anotarlo")
            onNodeWithText("Energía").assertDoesNotExist()
            runOnIdle { nav.open(Route.History("Mañana")) }
            onNodeWithText("Energía 2 · Pasos 8000 · He dormido bien").assertExists()
            runOnIdle { nav.open(Tab.TODAY) }
            touch("Mañana")
            touch("Quitar de hechas")
            runOnIdle { assertEquals(0, marks("Mañana").size) }
        }
        // Everything is as it was after opening the app again.
        reopen()
        assertEquals(2, db.snapshot.actions["Mañana"]!!.measures.size)
    }

    @Test fun numbersAreNotedWithTheirUnitAndDecimals() {
        db.write { put(daily("Entrenar", Importance.ESSENTIAL)) }
        fun marks() = store.data.records.of("Entrenar")
        fun measures() = store.data.actions.getValue("Entrenar").measuresAsked
        phone {
            runOnIdle { nav.open(Route.EditAction("Entrenar")) }
            touch("Más opciones")
            write("Añadir algo que anotar", "Nada")
            touch("Cancelar")
            runOnIdle { assertEquals(emptyList(), measures()) }
            write("Añadir algo que anotar", "Distancia")
            touch("Un número")
            onNode(hasText("Unidad, como páginas, km o kg") and hasSetTextAction()).performTextInput("km")
            onNode(hasText("Lo normal, si quieres") and hasSetTextAction()).performTextInput("x")
            onNodeWithText("Guardar").assertIsNotEnabled()
            onNode(hasText("Lo normal, si quieres") and hasSetTextAction()).performTextReplacement("5,5")
            touch("Sumarlo en el historial")
            shot("number-dialog")
            touch("Guardar")
            onNodeWithText("número, km, normalmente 5,5").assertExists()
            runOnIdle { nav.back() }

            // With a usual value a touch is enough, and it can be put right afterwards.
            onNodeWithText("5,5 km").assertExists()
            touch("Entrenar")
            val distance = measures().single().first
            runOnIdle { assertEquals(mapOf(distance to 5.5), marks().single().measures) }
            openDone()
            touch("Entrenar")
            onNode(hasText("Distancia, km") and hasSetTextAction()).performTextReplacement("7,25")
            touch("Guardar")
            onNodeWithText("Distancia 7,25 km").assertExists()
            runOnIdle { assertEquals(mapOf(distance to 7.25), marks().single().measures) }
            touch("Entrenar")
            touch("Quitar de hechas")
            hold("Entrenar")
            touch("Hecho, con otros valores")
            onNode(hasText("Distancia, km") and hasSetTextAction()).performTextReplacement("6")
            touch("Hecho")
            runOnIdle { assertEquals(mapOf(distance to 6.0), marks().single().measures) }

            // Several at once, and one without a usual value is asked for.
            runOnIdle {
                store.save(store.data.actions.getValue("Entrenar").run { copy(measures = measures + ("w" to Measure("Peso", order = 5.0, isNumber = true, unit = "kg")) + ("e" to Measure("Energía", order = 6.0))) })
                store.undo(store.data.agenda.today(store.today).done.single())
            }
            touch("Entrenar")
            onNodeWithText("Hecho").assertIsNotEnabled()
            onNode(hasText("Peso, kg") and hasSetTextAction()).performTextInput("72.5")
            touchIcon("Energía: 4")
            shot("noting-numbers")
            touch("Hecho")
            onNodeWithText("Distancia 5,5 km · Peso 72,5 kg · Energía 4").assertExists()
            runOnIdle { nav.open(Route.History("Entrenar")) }
            onNodeWithText("1 vez · 5,5 km").assertExists()
            onNodeWithText("72,5 kg").assertExists()
            onNodeWithText("Distancia, media de 28 días").assertDoesNotExist()
            shot("numbers-history")
        }
        reopen()
        assertEquals(setOf(5.5, 72.5, 4.0), db.snapshot.records.of("Entrenar").single().measures.values.toSet())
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
        store.note(store.data.agenda.today(store.today).done.single(), mapOf("e" to 3.0), "")
        assertEquals(mapOf("e" to 3.0), store.data.records.of("Diaria").single().measures)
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

    @Test fun aReminderAsksForWhatIsNotedOnItsDay() {
        db.write { put(daily("Correr", Importance.ESSENTIAL).withMeasure("energy", measureOf("Energía", 0.0))) }
        store = AppStore(db) { time }
        time = LocalDateTime(2026, 3, 12, 9, 0)
        val yesterday = LocalDate(2026, 3, 11)
        fun ask() = store.notingFor(yesterday, "Correr", {}) { measures, note -> store.completeFor(yesterday, "Correr", measures, note) }
        ask()!!.onSave(mapOf("energy" to 4.0), "Con lluvia")
        val done = store.data.agenda.today(yesterday).done.single()
        assertEquals(mapOf("energy" to 4.0) to "Con lluvia", done.measures to done.note)
        assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Correr" })
        // It was already done, here or on another phone.
        assertNull(ask())
    }

    @Test fun someThingsAreNeverOfferedForTheDay() {
        sample()
        db.write {
            for ((id, name) in listOf("t" to "recados", "no" to "esperar")) put(Tag(id, name))
            put(Action("Zapatos", "Recoger los zapatos", start, tags = mapOf("t" to true, "no" to true)))
            put(Settings(taskOrder = listOf("t", "casa")))
        }
        phone {
            onNodeWithText("Tarea del día: ¿«Recoger los zapatos»?").assertExists()
            runOnIdle { nav.open(Route.TaskOrder) }
            touch("Elegir qué no se propone")
            touch("#esperar")
            runOnIdle { assertEquals(listOf("t", "casa") to setOf("no"), store.data.settings.run { taskOrder to taskNever }) }
            shot("task-never")
            // Nothing is in both lists.
            touch("Elegir qué no se propone")
            touch("#recados")
            runOnIdle { assertEquals(listOf("casa") to setOf("no", "t"), store.data.settings.run { taskOrder to taskNever }) }
            write("Nueva etiqueta", "recados")
            runOnIdle { assertEquals(listOf("casa", "t") to setOf("no"), store.data.settings.run { taskOrder to taskNever }) }
            runOnIdle { nav.back() }
            onNodeWithText("Tarea del día: ¿«Recoger los zapatos»?").assertDoesNotExist()
            // It can still be chosen.
            touch("Elegir otra")
            onNodeWithText("Recoger los zapatos").performScrollTo().assertExists()
            touch("Cancelar")
            runOnIdle { nav.open(Route.TaskOrder) }
            onNodeWithContentDescription("Quitar #esperar").performScrollTo().performClick()
            runOnIdle { nav.back() }
            runOnIdle { assertEquals("Medidas" to emptySet(), store.data.taskByOrder(store.today)?.id to store.data.settings.taskNever) }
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
            drag("Cambiar de sitio #recados", -60f)
            runOnIdle { assertEquals(listOf("t", "casa"), store.data.settings.taskOrder) }
            touchIcon("Cambiar de sitio #recados")
            touch("Bajar")
            runOnIdle { assertEquals(listOf("casa", "t"), store.data.settings.taskOrder) }
            write("Nueva etiqueta", "#papeleo")
            // One that is already in the list is not repeated.
            write("Nueva etiqueta", "Recados")
            waitForIdle()
            val made = store.data.tags.values.single { it.name == "papeleo" }.id
            assertEquals(listOf("casa", "t", made), store.data.settings.taskOrder)
            shot("task-order-new-tag")
            touchIcon("Cambiar de sitio #recados")
            touch("Subir")
            repeat(3) { runOnIdle { nav.back() } }
            shot("task-offered")
            onNodeWithText("Tarea del día: ¿«Recoger los zapatos»?").performScrollTo().performClick()
            runOnIdle { assertEquals("Zapatos", store.data.days[store.today.toString()]?.task) }
        }
    }

    @Test fun aLongOrderScrollsWhileDragging() {
        val tags = (1..30).map { Tag("t$it", "etiqueta $it") }
        db.write { for (tag in tags) put(tag); put(Settings(taskOrder = tags.map { it.id })) }
        phone {
            runOnIdle { nav.open(Route.TaskOrder) }
            val lines = onNodeWithContentDescription("Cambiar de sitio #etiqueta 30").performScrollTo()
            // Only the finger at the edge takes it to the top, without touching the list again.
            lines.performTouchInput {
                down(center)
                moveBy(Offset(0f, -100f))
            }
            waitForIdle()
            val top = lines.fetchSemanticsNode().positionInRoot.y
            lines.performTouchInput { moveBy(Offset(0f, 150f - top)) }
            mainClock.advanceTimeBy(300)
            shot("task-order-dragging")
            mainClock.advanceTimeBy(5_000)
            lines.performTouchInput { up() }
            waitForIdle()
            assertEquals(listOf("t30") + tags.dropLast(1).map { it.id }, store.data.settings.taskOrder)
        }
    }

    @Test fun choosingAValueMovesNothing() {
        val meanings = mapOf(1 to "Poca", 3 to "Una explicación larga, que necesita más de una línea para decir todo lo que hace falta saber de este valor", 5 to "Mucha")
        db.write {
            put(daily("Mañana", Importance.ESSENTIAL) {
                copy(measures = mapOf("e" to Measure("Energía", 1, 5, 1.0, meanings = meanings), "p" to Measure("Pulso", 0, 200, 2.0, meanings = meanings), "f" to Measure("Fatiga", order = 3.0)))
            })
        }
        phone {
            touch("Mañana")
            fun places() = listOf(onNodeWithContentDescription("Fatiga: 3"), onNode(hasText("Nota") and hasSetTextAction()), onNodeWithText("Hecho")).map { it.getBoundsInRoot() }
            val before = places()
            shot("noting-empty")
            onNodeWithText(meanings.getValue(3)).assertDoesNotExist()
            for (value in listOf(1, 3, 5)) {
                onNodeWithContentDescription("Energía: $value", substring = true).performClick()
                onNode(hasText("Pulso", substring = true) and hasSetTextAction()).performTextReplacement("$value")
                waitForIdle()
                assertEquals(2, onAllNodesWithText(meanings.getValue(value)).fetchSemanticsNodes().size)
                assertEquals(before, places(), "$value")
                shot("noting-$value")
            }
        }
    }

    @Test fun whatEachValueMeansIsSeenWhenMarking() {
        val energy = "**Energía (1–5)**\n" + listOf("Agotado: muy poca", "Baja: menos de lo habitual", "Normal: la de siempre", "Alta: más de lo habitual", "Muy alta: con ganas de todo")
            .withIndex().joinToString("\n") { (i, text) -> "- ${i + 1} = $text" }
        val fatigue = "**Fatiga / agujetas (0–4)**\n" + listOf("Nada", "Ligera", "Moderada", "Alta", "Limitante").withIndex().joinToString("\n") { (i, text) -> "- $i = $text: se nota" }
        db.write { put(daily("Mañana", Importance.ESSENTIAL) { withMeasure("e", measureOf(energy, 1.0)).withMeasure("f", Measure("Fatiga", order = 2.0)) }) }
        fun saved() = store.data.actions.getValue("Mañana")
        phone {
            touch("Mañana")
            touchIcon("Energía: 2. Baja: menos de lo habitual")
            onNodeWithText("Baja: menos de lo habitual").assertExists()
            touchIcon("Fatiga: 4")
            shot("noting-meanings")
            onNode(hasText("Nota") and hasSetTextAction()).performScrollTo().performTextInput("Una nota larga\n\n" + "que sigue y sigue ".repeat(20))
            touch("Hecho")
            openDone()
            onNodeWithText("Energía 2 · Fatiga 4").assertExists()
            shot("done-noted")

            runOnIdle { nav.open(Route.EditAction("Mañana")) }
            // Out from under the message.
            onNodeWithText("Añadir algo que anotar").performScrollTo()
            repeat(2) { mainClock.advanceTimeBy(6_000) }
            onNodeWithText("Fatiga").performScrollTo().performClick()
            onNode(hasText("Fatiga") and hasSetTextAction()).performTextReplacement(fatigue)
            shot("measure-other-scale")
            onNodeWithText("Repartirlo en orden: 0 pasa a ser 1").performScrollTo().performClick()
            touch("Guardar")
            waitForIdle()
            assertEquals(listOf("Energía", "Fatiga"), saved().measuresAsked.map { it.second.name })
            assertEquals("Alta: se nota", saved().measures.getValue("f").meanings[4])
            assertEquals("Baja: menos de lo habitual", saved().measures.getValue("e").meanings[2])
            assertEquals("Fatiga / agujetas", saved().note)
            assertEquals(mapOf("e" to 2.0, "f" to 4.0), store.data.records.of("Mañana").single().measures)

            write("Añadir algo que anotar", "Ánimo\n0 = fatal\n3 = genial")
            onNode(hasText("fatal") and hasSetTextAction()).assertExists()
            touch("Guardar")
            waitForIdle()
            val mood = saved().measuresAsked.last().second
            assertEquals(Measure("Ánimo", 0, 3, mood.order, meanings = mapOf(0 to "fatal", 3 to "genial")), mood)
        }
    }

    @Test fun attributesAndCoins() {
        sample()
        db.write {
            put(store0().settings.copy(attributes = true, coins = true))
            put(Attribute("f", "Fuerza"))
            put(Attribute("s", "Sabiduría", 1.0))
            put(Prize("cine", "Tarde de cine", 5))
            put(store0().actions.getValue("Meditar").copy(gains = mapOf(start to Gain(mapOf("f" to 2), coins = 6))))
        }
        phone {
            touch("Meditar")
            onNodeWithText("Meditar, hecho. +2 Fuerza, +6 monedas").assertExists()
            shot("mark-gives")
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

    @Test fun aDayNotMarkedIsCorrectedFromTheHistory() {
        sample()
        phone {
            runOnIdle {
                done("Meditar", 3, 5, 9)
                nav.open(Tab.REVIEW)
            }
            touch("Estadísticas")
            touch("Mes")
            onNodeWithText("Meditar").performScrollTo().performClick()
            waitForIdle()
            shot("history-not-marked")
            // From the 2nd to the 10th, but for the three that were done. Today has not ended.
            assertEquals(6, onAllNodesWithText("sin marcar").fetchSemanticsNodes().size)
            onNodeWithText("Miércoles, 11 de marzo").assertDoesNotExist()
            touch("Martes, 10 de marzo")
            onNodeWithText("Martes, 10 de marzo").assertExists()
            touch("Meditar")
            runOnIdle {
                assertTrue(store.data.records.of("Meditar").any { it.day == LocalDate(2026, 3, 10) })
                // Going back leads to today, and only from there out of the app.
                assertTrue(nav.canGoBack)
                nav.back()
            }
            waitForIdle()
            runOnIdle {
                assertEquals(store.today, store.shownDay)
                assertEquals(Tab.TODAY to null, nav.tab to nav.route)
                assertFalse(nav.canGoBack)
                nav.open(Route.History("Meditar"))
            }
            waitForIdle()
            assertEquals(5, onAllNodesWithText("sin marcar").fetchSemanticsNodes().size)
        }
    }

    @Test fun touchingTodayBelowLeavesTheEarlierDay() {
        sample()
        phone {
            for (from in listOf(null, "Siguientes")) {
                touchIcon("Día anterior")
                onNodeWithText("Martes, 10 de marzo").assertExists()
                if (from != null) touch(from)
                // On another day, only the button below says «Hoy».
                touch("Hoy")
                waitForIdle()
                onNodeWithText("Martes, 10 de marzo").assertDoesNotExist()
                runOnIdle { assertEquals(store.today, store.shownDay) }
            }
        }
    }

    @Test fun theHistoryOfSomethingToAvoidSaysHowManyDaysWereOvercome() {
        sample()
        phone {
            runOnIdle { nav.open(Route.History("Bebidas azucaradas")) }
            waitForIdle()
            // Nothing has happened yet, and that is good news to show. From the 2nd to the 10th.
            onNodeWithText("9 de 9 días").assertExists()
            onNodeWithText("Todavía no hay nada anotado").assertDoesNotExist()
            runOnIdle {
                for (day in listOf(4, 4, 7)) {
                    store.show(LocalDate(2026, 3, day))
                    store.happened(store.data.agenda.today(store.shownDay).avoid.single())
                }
                store.show(store.today)
            }
            waitForIdle()
            shot("history-avoid")
            onNodeWithText("7 de 9 días").assertExists()
            onNodeWithText("ocurrió 2 veces").assertExists()
            touch("Sábado, 7 de marzo")
            runOnIdle { assertEquals(LocalDate(2026, 3, 7), store.shownDay) }
        }
    }

    @Test fun theHistorySaysWhichWeeksWereLeftHalfway() {
        db.write { put(Action("Correr", "Correr", start, routine = mapOf(start to Routine(Cadence.Quota(3, Period.WEEK))))) }
        time = LocalDateTime(2026, 3, 18, 9, 0)
        phone {
            runOnIdle {
                done("Correr", 3)
                nav.open(Route.History("Correr"))
            }
            waitForIdle()
            shot("history-weeks")
            onNodeWithText("1 de 3 veces").assertExists()
            onNodeWithText("Semana del 9 de marzo").assertExists()
            touch("Semana del 2 de marzo")
            onNodeWithText("Domingo, 8 de marzo").assertExists()
            runOnIdle { assertTrue(store.data.agenda.today(store.shownDay).pending.any { it.action.id == "Correr" }) }
        }
    }

    /** Four weeks of somebody who does most things and rests for some days. Today is Wednesday, 25 March. */
    private fun fourWeeks() {
        sample()
        time = LocalDateTime(2026, 3, 25, 9, 0)
        db.write {
            put(Area("aprender", "Aprender", order = 4.0))
            put(Area("amigos", "Amigos", order = 5.0))
            put(db.snapshot.actions.getValue("Caligrafía").copy(place = "aprender"))
            put(db.snapshot.actions.getValue("Leer").copy(place = "aprender", gains = mapOf(start to Gain(mapOf("sabiduria" to 1), 3))))
            put(db.snapshot.actions.getValue("Ejercicio de fuerza").copy(gains = mapOf(start to Gain(mapOf("fuerza" to 2), 5))))
            put(Attribute("fuerza", "Fuerza", 1.0))
            put(Attribute("sabiduria", "Sabiduría", 2.0))
            put(db.snapshot.settings.copy(attributes = true, coins = true, rests = mapOf(LocalDate(2026, 3, 9) to Rest.ONLY_ESSENTIAL, LocalDate(2026, 3, 10) to Rest.NONE)))
        }
    }

    private fun liveFourWeeks() {
        done("Meditar", 2, 3, 4, 5, 7, 9, 10, 11, 13, 16, 17, 19, 21, 23, 24, 25)
        done("Ejercicio de fuerza", 2, 4, 9, 17, 20, 23, 24, 25)
        done("Leer", 2, 3, 4, 6, 10, 11, 12, 16, 17, 18, 22, 24)
        done("Caligrafía", 3, 11, 17, 18)
        done("Maleta", 11)
    }

    @Test fun aWeekIsSeenNextToTheThreeBefore() {
        fourWeeks()
        phone {
            runOnIdle {
                liveFourWeeks()
                nav.open(Route.Stats)
            }
            waitForIdle()
            shot("compare-1")
            onNodeWithText("Con las semanas anteriores").performScrollTo()
            onNodeWithText("Esta semana").assertExists()
            onNodeWithText("Del 23 al 25 de marzo").assertExists()
            onNodeWithText("Del 9 al 11 de marzo · 1 día de descanso").assertExists()
            onNodeWithText("Áreas con más que antes").assertExists()
            onNodeWithText("Áreas con menos que antes").assertExists()
            onNodeWithText("Hogar, Amigos").assertExists()
            onNodeWithText("1, 2 y 3 semanas antes: +2, +2 y +4").assertExists()
            onNodeWithText("Fuerza").performScrollTo()
            shot("compare-2")
            onNodeWithText("3 semanas antes").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("Del 2 al 4 de marzo").assertExists()
            touch("Esencial")
            waitForIdle()
            shot("compare-week")
            onNodeWithText("3 veces · 45 min").assertExists()
            touch("Ver la semana entera")
            waitForIdle()
            onNodeWithText("Semana del 2 de marzo").assertExists()
            onNodeWithText("Ver la semana entera").assertDoesNotExist()
            onNodeWithText("Salud").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("Semana del 2 de marzo").assertExists()
            runOnIdle { nav.back(); nav.back() }
            onNodeWithText("Estadísticas").assertExists()
        }
        phone(dark = true) {
            runOnIdle { nav.open(Route.Stats) }
            waitForIdle()
            shot("compare-dark")
        }
        phone(look = Look.INK) {
            runOnIdle { nav.open(Route.Stats) }
            waitForIdle()
            shot("compare-ink")
            touch("Mes")
            waitForIdle()
            onNodeWithText("Por importancia").assertExists()
            onNodeWithText("Cuando haya meses anteriores, saldrán aquí para comparar.").assertExists()
        }
        phone(fontScale = 1.8f) {
            runOnIdle { nav.open(Route.Stats) }
            waitForIdle()
            onNodeWithText("Con las semanas anteriores").performScrollTo()
            shot("compare-large")
        }
    }

    @Test fun anAreaOfTheStatisticsShowsWhatWasDone() {
        sample()
        phone {
            runOnIdle {
                done("Meditar", 9, 10)
                done("Ejercicio de fuerza", 9)
                nav.open(Route.Stats)
            }
            onNodeWithText("Salud").performScrollTo().performClick()
            waitForIdle()
            shot("stats-area")
            onNodeWithText("2 veces · 30 min").assertExists()
            onNodeWithText("1 vez · 40 min").assertExists()
            touch("Meditar")
            onNodeWithText("Historial").assertExists()
            runOnIdle { nav.back() }
            onNodeWithText("Ejercicio de fuerza").assertExists()
            runOnIdle { nav.back() }
            onNodeWithText("Estadísticas").assertExists()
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

    @Test fun holdingAnArrowGoesToAnyDate() {
        sample()
        db.write { put(Action("Pasaporte", "Renovar el pasaporte", start, due = LocalDate(2026, 3, 25))) }
        fun ComposeUiTest.pick(date: String) {
            onNode(hasText(java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(java.sql.Date.valueOf(date)), substring = true) and hasAnyAncestor(isDialog())).performClick()
            touch("Aceptar")
            waitForIdle()
        }
        fun ComposeUiTest.holdArrow(name: String) {
            onNodeWithContentDescription(name).performTouchInput { longClick() }
            waitForIdle()
        }
        phone {
            holdArrow("Día anterior")
            pick("2026-03-03")
            onNodeWithText("Martes, 3 de marzo").assertExists()
            holdArrow("Día siguiente")
            pick("2026-03-25")
            shot("coming-day")
            onNodeWithText("Miércoles, 25 de marzo").assertExists()
            onNodeWithText("Renovar el pasaporte").assertExists()
            onNodeWithText("Meditar").assertExists()
            // What is late now is not taken there.
            onNodeWithText("Pagar el recibo del agua").assertDoesNotExist()
            touchIcon("Día siguiente")
            onNodeWithText("Jueves, 26 de marzo").assertExists()
            onNodeWithText("Renovar el pasaporte").assertDoesNotExist()
            // However many days one has seen, going back leads to the present one.
            runOnIdle { nav.back() }
            waitForIdle()
            runOnIdle { assertEquals(store.today to null, store.shownDay to nav.route) }

            touchIcon("Más opciones")
            touch("Ir a una fecha")
            pick("2026-03-12")
            onNodeWithText("Jueves, 12 de marzo").assertExists()
            touchIcon("Día anterior")
            waitForIdle()
            runOnIdle { assertEquals(store.today to null, store.shownDay to nav.route) }
        }
    }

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
}
