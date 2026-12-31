// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Cadence
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Period
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.Routine
import gtd.core.Stats
import gtd.core.Status
import gtd.core.Tag
import gtd.core.at
import gtd.core.log.Kinds
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

@OptIn(ExperimentalTestApi::class)
class AppTest : PhoneTest() {
    @Test fun whatIsSharedManyTimesDoesNotFillTheBox() {
        store = AppStore(db) { time }
        store.draft = "A medias"
        repeat(5) { store.addToDraft("x".repeat(60_000)) }
        assertTrue(store.draft.startsWith("A medias\nx"))
        assertTrue(store.draft.length <= 100_001)
    }

    @Test fun whatHasNoPlaceCanBeFound() {
        db.write {
            put(Area("casa", "Hogar"))
            put(Action("a", "Aprender a coser", start, status = mapOf(start to Status.PAUSED)))
            put(Action("b", "Regar", start, place = "casa"))
            put(Action("c", "De un área borrada", start, place = "gone"))
        }
        phone {
            openAreas()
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
            openAreas()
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

    @Test fun areasAndProjects() {
        sample()
        phone {
            openAreas()
            shot("areas")
            touch("Reformar el baño")
            shot("project")
            write("Añadir una acción", "Elegir los azulejos")
            onNodeWithText("Elegir los azulejos").assertExists()
            touchIcon("Más opciones")
            touch("Borrar")
            waitForIdle()
            shot("project-delete")
            onNodeWithText("Quedan 3 acciones abiertas. ¿Qué hago con ellas?").assertExists()
            touch("Cancelar")
            assertTrue("bano" in store.data.projects)

            touchIcon("Más opciones")
            touch("Borrar")
            touch("Borrar también las acciones")
            waitForIdle()
            onNodeWithText("Reformar el baño").assertDoesNotExist()
            assertFalse("Medidas" in store.data.actions)
            touch("Deshacer")
            onNodeWithText("Reformar el baño").assertExists()
            assertEquals(3, store.data.actions.values.count { it.place == "bano" })

            touch("Reformar el baño")
            touchIcon("Más opciones")
            touch("Borrar")
            touch("Conservar las acciones, en Hogar")
            waitForIdle()
            assertFalse("bano" in store.data.projects)
            assertEquals(3, store.data.actions.values.count { it.place == "casa" })
            touch("Deshacer")
            waitForIdle()
        }
        assertEquals(3, db.snapshot.actions.values.count { it.place == "bano" })
        assertTrue("bano" in db.snapshot.projects)
    }

    @Test fun aProjectWithNothingOpenIsDeletedWithoutAsking() {
        db.write {
            put(Project("p", "Pintar", start))
            put(Action("a", "Comprar pintura", start, place = "p"))
        }
        phone {
            runOnIdle {
                store.complete(store.data.agenda.today(store.today).pending.firstOrNull { it.action.id == "a" } ?: Pending(store.data.actions.getValue("a"), null))
                nav.open(Route.ShowPlace("p"))
            }
            touchIcon("Más opciones")
            touch("Borrar")
            waitForIdle()
            assertTrue(store.data.projects.isEmpty() && store.data.actions.isEmpty())
        }
    }

    @Test fun editingTextSavesItself() {
        sample()
        phone {
            openAreas()
            touch("Hogar")
            shot("area")
            onNode(hasText("Hacia dónde quieres que vaya")).performTextInput("Una casa tranquila")
            touchIcon("Volver")
            onNodeWithText("Una casa tranquila").assertExists()
        }
    }

    @Test fun startingFromNothing() = phone {
        shot("start")
        touch("Empezar")
        onNodeWithText("Todavía no hay nada").assertExists()
        openAreas()
        onNodeWithText("Hogar").assertExists()
        assertEquals(4, db.snapshot.areas.size)
    }

    @Test fun theExampleAreasCanComeLater() {
        db.write { put(Area("s", "Salud")) }
        phone {
            openAreas()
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
            openAreas()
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

    @Test fun searchingAndTheTrash() {
        sample()
        phone {
            openAreas()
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
            touch("Recuperar")
            assertEquals("Jardín", db.snapshot.areas.getValue("jardin").name)
        }
    }

    @Test fun whatIsErasedFromTheTrashDoesNotComeBack() {
        sample()
        phone {
            openAreas()
            touchIcon("Buscar")
            onNode(hasSetTextAction()).performTextInput("jardin")
            onNodeWithText("Jardín").performClick()
            touchIcon("Más opciones")
            touch("Borrar")
            waitForIdle()
            touchIcon("Volver")
            touchIcon("Más opciones")
            touch("Papelera")
            touch("Jardín")
            shot("trash-options")
            touch("Eliminar para siempre")
            shot("trash-erase")
            touch("Eliminar")
            waitForIdle()
            onNodeWithText("No hay nada borrado").assertExists()
            onNodeWithText("Deshacer").assertDoesNotExist()
            assertTrue(db.deletedInLastDays(30).isEmpty())
        }
    }

    @Test fun whileCapturingOneSeesWhatIsAlreadyThere() {
        sample()
        phone {
            runOnIdle { store.complete(store.data.agenda.today(store.today).pending.single { it.action.id == "Pagar" }) }
            touchIcon("Capturar")
            touch("Mañana")
            val field = onNode(hasSetTextAction())
            field.performTextInput("Pagar recibo agua")
            onNodeWithText("Acción · Hecha · hoy").assertExists()
            field.performTextReplacement("Filtro cafetera")
            onNodeWithText("Bandeja").assertExists()
            shot("capture-similar")
            touch("Comprar un filtro para la cafetera")
            onNodeWithText("¿Qué es?").assertExists()
            touchIcon("Volver")
            // Looking loses neither the text nor the date.
            touch("Guardar")
            waitForIdle()
            assertEquals(store.today.plus(1, DateTimeUnit.DAY), store.data.actions.values.single { it.name == "Filtro cafetera" }.due)
            assertEquals(2, store.data.captures.size)
            touchIcon("Capturar")
            onNodeWithText("Ya tienes algo parecido").assertDoesNotExist()
        }
    }

    @Test fun searchingFromNextTellsHowThingsAre() {
        sample()
        db.write { put(Action("Pan", "Hornear pan", start, status = mapOf(start to Status.PAUSED))) }
        phone {
            touch("Siguientes")
            touchIcon("Buscar")
            onNode(hasSetTextAction()).performTextInput("pan")
            onNodeWithText("Acción · En pausa").assertExists()
            shot("search")
            touch("Aprender a hacer pan")
            touch("Algún día")
            waitForIdle()
            assertEquals(listOf("c1"), store.data.captures.keys.toList())
        }
    }

    @Test fun importFromTodoist() {
        val todoist = object : Platform.Bare() {
            override suspend fun fetch(url: String, token: String) = when {
                token != "good" -> throw FetchException(401)
                "projects" in url -> """{"results":[{"id":"h","name":"Hogar"}]}"""
                "labels" in url -> """{"results":[{"name":"jardin"},{"name":"x_viaje"},{"name":"3-30min"}]}"""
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
            fun tags() = store.data.tags.values.map { it.name }.toSet()
            assertEquals(setOf("jardin", "x_viaje"), tags())
            assertEquals(setOf("Meditar", "Pintar la valla"), store.data.actions.values.map { it.name }.toSet())
            assertEquals(5, store.imported.size)

            runOnIdle { store.undoImport() }
            assertTrue(store.data.actions.isEmpty() && store.data.areas.isEmpty() && store.imported.isEmpty())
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
            shot("inbox-suggested")
            touch("Propuestas de asistentes")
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

    @Test fun aLinkAsksBeforeAddingOrMarking() {
        db.write { put(daily("Correr", Importance.ESSENTIAL)) }
        val inbox = { store.inbox.map { it.text } }
        phone {
            store.draft = "A medias"
            fun link(what: String, id: String?, vararg values: Pair<String, String>) = runOnIdle { nav.follow(what, id, values.toMap()::get) }
            fun yes(text: String) {
                onNodeWithText(text).assertIsNotEnabled()
                mainClock.advanceTimeBy(SEEN_MILLIS + 100)
                touch(text)
                waitForIdle()
            }
            link("new", null, "text" to "Comprar leche")
            onNodeWithText("Comprar leche").assertExists()
            shot("link-new")
            touch("Cancelar")
            waitForIdle()
            assertEquals(emptyList(), inbox())
            link("new", null, "text" to "Comprar leche", "due" to "no")
            yes("Añadir")
            assertEquals(listOf("Comprar leche") to "A medias", inbox() to store.draft)
            link("new", null, "text" to "Dentista", "due" to "2026-03-12", "time" to "18:00")
            yes("Añadir")
            assertEquals(LocalDate(2026, 3, 12) to LocalTime(18, 0), store.data.actions.values.single { it.name == "Dentista" }.run { due to time })
            fun isDone() = store.data.agenda.today(store.today).done.any { it.action.id == "Correr" }
            link("done", "Correr")
            assertFalse(isDone())
            yes("Hecho")
            assertTrue(isDone())
            link("done", "Correr")
            onNodeWithText("No se puede marcar").assertExists()
            touch("Entendido")
            waitForIdle()
            assertNull(nav.asked)
        }
    }

    @Test fun deletingOrHidingWhatAnAssistantSaysAlwaysWarns() {
        sample()
        val action = db.snapshot.actions.values.first { !it.isRoutine }
        db.write {
            put(Area("old", "Antigua", status = mapOf(start to Status.CLOSED)))
            put(Proposal("1", start, ProposalKind.CHANGE, action = action.id, place = "old", time = 1))
            put(Proposal("2", start, ProposalKind.DELETE, action = action.id, time = 2))
        }
        phone {
            touch("Siguientes")
            touch("Bandeja")
            touch("Propuestas de asistentes")
            fun warned(text: String, picture: String) {
                accept()
                onNodeWithText("$text (5)").assertIsNotEnabled()
                shot(picture)
                mainClock.advanceTimeBy(4_000)
                onNodeWithText("$text (1)").assertIsNotEnabled()
                mainClock.advanceTimeBy(1_500)
                touch(text)
                waitForIdle()
            }
            warned("Llevar", "proposal-hide")
            assertEquals("old", store.data.actions.getValue(action.id).place)
            accept()
            touch("Cancelar")
            waitForIdle()
            assertTrue(action.id in store.data.actions)
            warned("Borrar", "proposal-delete")
            assertTrue(action.id !in store.data.actions && store.recentlyDeleted().any { it.id == action.id })
        }
    }

    @Test fun erasingLeavesWhatThePersonWants() {
        for (name in listOf("Nada", "Algo", "Nombre")) db.write { put(daily(name, Importance.ESSENTIAL)) }
        phone {
            runOnIdle {
                listOf("Nada", "Algo", "Nombre").forEach { done(it, 9, 10) }
                for (name in listOf("Nada", "Algo", "Nombre")) store.delete(store.data.actions.getValue(name))
                nav.open(Route.Trash)
            }
            for ((name, choice) in listOf("Nada" to "No dejar nada", "Algo" to "Dejar que algo se hizo", "Nombre" to "Conservar solo el nombre")) {
                touch(name)
                touch("Eliminar para siempre")
                touch(choice)
                shot("erase-$name")
                touch("Eliminar")
                waitForIdle()
            }
            fun left() = Stats(store.data, start, store.today, store.today).actionsOf(null).associate { it.name to it.times }
            assertEquals(mapOf("" to 2, "Nombre" to 2), left())
            runOnIdle { db.eraseOld(0) }
            assertEquals(mapOf("" to 2, "Nombre" to 2), left())
            assertTrue(store.data.actions.isEmpty() && db.deletedInLastDays(30).none { it is Action })
        }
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

    @Test fun linksLeadToWhatTheyName() {
        sample()
        val copied = ArrayList<String>()
        phone(platform = object : Platform.Bare() { override fun copy(text: String) { copied += text } }) {
            openAreas()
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
        nav.follow("new", null) { null }
        assertNull(nav.asked)
        assertEquals(Tab.REVIEW to null, nav.tab to nav.route)
    }

    @Test fun whatTheWidgetOpensHasOnlyTodayBehind() {
        sample()
        phone {
            openAreas()
            touch("Reformar el baño")
            runOnIdle { nav.openOverToday(Route.EditAction("Leer")) }
            onNodeWithText("Rutina").assertExists()
            runOnIdle { nav.openOverToday(Route.EditAction("Cita")) }
            onNodeWithText("Pedir cita en la peluquería").assertExists()
            touchIcon("Volver")
            runOnIdle { assertEquals(Tab.TODAY to null, nav.tab to nav.route) }
            // It may have been deleted since the widget was drawn.
            runOnIdle { nav.openOverToday(Route.EditAction("no")) }
            runOnIdle { assertEquals(Tab.TODAY to null, nav.tab to nav.route) }
            // What has not been saved stays.
            runOnIdle { nav.open(Route.EditRoutine("Leer")) }
            touch("Varias veces por semana o mes")
            runOnIdle { nav.openOverToday(Route.EditAction("Cita")) }
            runOnIdle { assertEquals(Route.EditRoutine("Leer"), nav.route) }
        }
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
            openAreas()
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

    @Test fun anAreaProposesWhatItsNewActionsGive() {
        sample()
        db.write {
            put(store0().settings.copy(attributes = true))
            put(Attribute("f", "Fuerza"))
        }
        phone {
            openAreas()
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

    @Test fun whatAnAreaProposesCanAlsoGoToTheActionsItHas() {
        val old = Gain(mapOf("f" to 1))
        val byHand = Gain(mapOf("f" to 5))
        db.write {
            put(store0().settings.copy(attributes = true))
            put(Attribute("f", "Fuerza"))
            put(Area("a", "Deporte", gain = old))
            put(Area("b", "Montaña", parent = "a"))
            put(Area("c", "Piscina", parent = "a", gain = old))
            put(Action("same", "Correr", start, place = "a", gains = mapOf(start to old)))
            put(Action("none", "Remar", start, place = "b"))
            put(Action("hand", "Escalar", start, place = "a", gains = mapOf(start to byHand)))
            put(Action("other", "Nadar", start, place = "c", gains = mapOf(start to old)))
        }
        phone {
            runOnIdle { nav.open(Route.ShowPlace("a")) }
            onNodeWithText("Las acciones nuevas suman").performClick()
            touch("Listo")
            waitForIdle()
            onNodeWithText("Solo a las nuevas").assertDoesNotExist()
            onNodeWithText("Las acciones nuevas suman").performClick()
            touchIcon("Fuerza: más")
            touch("Listo")
            waitForIdle()
            shot("gain-apply")
            onNodeWithText("1 acción que ajustaste a mano no cambia.").assertExists()
            touch("Aplicarlo a las 2 que ya hay")
            waitForIdle()
            fun now() = store.data.actions.mapValues { (_, a) -> a.gains.at(store.today)?.attributes?.get("f") }
            assertEquals(mapOf("same" to 2, "none" to 2, "hand" to 5, "other" to 1), now())
            touch("Deshacer")
            waitForIdle()
            assertEquals(mapOf("same" to 1, "none" to null, "hand" to 5, "other" to 1), now())
        }
    }

    @Test fun deletingAnAreaAsksWhatToDoWithWhatIsInside() {
        db.write {
            put(Area("a", "Hogar"))
            put(Area("b", "Jardín", parent = "a"))
            put(Area("z", "Trabajo"))
            put(Project("p", "Reformar el baño", start, "a"))
            put(Goal("g", "Vivir sin trastos", start, "a"))
            put(Action("1", "Regar", start, place = "b"))
            put(Action("2", "Tomar medidas", start, place = "p"))
            put(Action("3", "Barrer", start, place = "a"))
            put(Area("empty", "Vacía"))
        }
        phone {
            fun askToDelete(id: String) {
                runOnIdle { nav.open(Route.ShowPlace(id)) }
                touchIcon("Más opciones")
                touch("Borrar")
                waitForIdle()
            }
            val before = store.data
            askToDelete("empty")
            assertFalse("empty" in store.data.areas)
            touch("Deshacer")
            waitForIdle()

            askToDelete("a")
            onNodeWithText("Dentro hay 3 acciones abiertas, 1 objetivo, 1 proyecto, 1 área. ¿Qué hago con ello?").assertExists()
            touch("Ver la lista")
            shot("area-delete")
            for (text in listOf("Barrer", "Reformar el baño: proyecto", "Tomar medidas", "Jardín: área", "Regar")) onAllNodesWithText(text).onLast().assertExists()
            touch("Moverlo a otra área")
            waitForIdle()
            // Only in the screen behind: it cannot go inside what is being deleted.
            onAllNodesWithText("Jardín").assertCountEquals(1)
            touch("Trabajo")
            waitForIdle()
            assertEquals(setOf("b", "z", "empty"), store.data.areas.keys)
            assertEquals("z", store.data.areas.getValue("b").parent)
            assertEquals("z", store.data.projects.getValue("p").place)
            assertEquals("z", store.data.goals.getValue("g").place)
            assertEquals(listOf("b", "p", "z"), listOf("1", "2", "3").map { store.data.actions.getValue(it).place })
            touch("Deshacer")
            waitForIdle()
            assertEquals(before.actions, store.data.actions)
            assertEquals(before.areas, store.data.areas)

            askToDelete("a")
            touch("Dejarlo sin sitio")
            waitForIdle()
            assertEquals(3, store.data.actions.size)
            assertEquals(null, store.data.place(store.data.actions.getValue("3").place))
            touch("Deshacer")
            waitForIdle()

            askToDelete("a")
            touch("Borrar también lo de dentro")
            waitForIdle()
            assertEquals(setOf("z", "empty"), store.data.areas.keys)
            assertTrue(store.data.actions.isEmpty() && store.data.projects.isEmpty() && store.data.goals.isEmpty())

            // All of it can come back together from the trash.
            runOnIdle { nav.open(Route.Trash) }
            touch("Hogar")
            waitForIdle()
            shot("trash-inside")
            onNodeWithText("6 cosas más de la papelera").assertExists()
            touch("Recuperar con lo que tenía dentro")
            waitForIdle()
            assertEquals(before.actions, store.data.actions)
            assertEquals(before.areas, store.data.areas)
            assertEquals(before.goals, store.data.goals)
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

    @Test fun stepsAndActionsCanBeMovedAndRenamed() {
        sample()
        db.write { for (i in 1..3) put(Action("t$i", "Tarea $i", start, place = "bano", order = i + 1.0)) }
        phone {
            runOnIdle { nav.open(Route.EditAction("Maleta")) }
            onNodeWithText("Cargador").performScrollTo()
            touchIcon("Cambiar de sitio Cargador")
            touch("Subir")
            waitForIdle()
            hold("Cargador")
            touch("Cambiar el nombre")
            onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Cargadores")
            touch("Aceptar")
            waitForIdle()
            assertEquals(listOf("Cargadores", "Ropa"), store.data.actions.getValue("Maleta").steps.values.sortedBy { it.order }.map { it.name })
            runOnIdle { nav.open(Route.ShowPlace("bano")) }
            touchIcon("Más opciones")
            touch("Ordenar lo de dentro")
            shot("arrange")
            touchIcon("Cambiar de sitio Tarea 3")
            touch("Al principio")
            waitForIdle()
            fun order() = store.data.actions.values.filter { it.place == "bano" }.sortedBy { it.order }.map { it.id }.filter { it.startsWith("t") }
            assertEquals(listOf("t3", "t1", "t2"), order())
            drag("Cambiar de sitio Tarea 2", -60f)
            assertEquals(listOf("t3", "t2", "t1"), order())
            drag("Cambiar de sitio Tarea 2", 60f)
            runOnIdle { nav.open(Route.EditAction("t1")) }
            touchIcon("Más opciones")
            touch("Bajar en la lista")
            waitForIdle()
            assertEquals(listOf("t3", "t2", "t1"), order())
            runOnIdle { nav.open(Route.EditAction("Maleta")) }
            onNodeWithContentDescription("Cambiar de sitio Cargadores").performScrollTo()
            drag("Cambiar de sitio Cargadores", 60f)
            waitForIdle()
            assertEquals(listOf("Ropa", "Cargadores"), store.data.actions.getValue("Maleta").steps.values.sortedBy { it.order }.map { it.name })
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
    @Test fun touchingAtRandomBreaksNothing() = touchAtRandom(822, 1782, 2f)

    @Test fun touchingAtRandomInAWideWindowBreaksNothing() = touchAtRandom(1580, 830, 1f)

    private fun touchAtRandom(width: Int, height: Int, density: Float) {
        sample()
        val seed = System.getProperty("seed")?.toLong() ?: 1L
        val random = Random(seed)
        val trail = ArrayDeque<String>()
        phone(size = Size(width.toFloat(), height.toFloat()), density = density) {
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
