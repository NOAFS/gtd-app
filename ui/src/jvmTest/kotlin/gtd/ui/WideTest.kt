// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Importance
import gtd.core.Rest
import gtd.core.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** Windows wider than a phone: tablets and computers. */
@OptIn(ExperimentalTestApi::class)
class WideTest : PhoneTest() {
    private fun computer(width: Int = 1580, height: Int = 830, look: Look = Look.DARK, fontScale: Float = 1f, test: ComposeUiTest.() -> Unit) =
        phone(look = look, fontScale = fontScale, size = Size(width.toFloat(), height.toFloat()), density = 1f, test = test)

    @Test fun howMuchIsSeenDependsOnTheRoom() {
        for ((size, layout) in listOf(
            // A phone, on its side, a small tablet, the same on its side, a tablet, and a laptop.
            (411 to 891) to Layout.NARROW, (891 to 411) to Layout.NARROW, (800 to 1280) to Layout.NARROW,
            (960 to 600) to Layout.PANEL, (1280 to 800) to Layout.TWO, (1580 to 830) to Layout.TWO,
        )) assertEquals(layout, Layout.of(size.first.dp, size.second.dp), "$size")
    }

    @Test fun theMenuIsInSightAndSoIsWhatOneOpens() {
        sample()
        db.write { put(daily("Pasear", Importance.IMPORTANT)) }
        computer {
            store.toggleGroup("IMPORTANT")
            store.toggleGroup("DONE")
            shot("wide-today")
            onNodeWithContentDescription("Más opciones").assertDoesNotExist()
            for (one in listOf("Capturar", "Calendario", "Jardín", "Meditar")) onNodeWithText(one).assertIsDisplayed()
            onNodeWithContentDescription("Ajustes").assertIsDisplayed()
            // Only the circle marks it.
            touchIcon("Marcar como hecho: Pasear")
            waitForIdle()
            assertNull(nav.route)
            runOnIdle { assertTrue(store.data.agenda.today(store.today).done.any { it.action.id == "Pasear" }) }
            touchIcon("Deshacer: Pasear")
            runOnIdle { assertTrue(store.data.agenda.today(store.today).done.none { it.action.id == "Pasear" }) }
            touch("Meditar")
            waitForIdle()
            shot("wide-action")
            assertEquals<Route?>(Route.EditAction("Meditar"), nav.route)
            runOnIdle { assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Meditar" }) }
            onNodeWithText("Ejercicio de fuerza · piernas").assertIsDisplayed()
            // Another one takes its place, and closing it leaves only the list.
            runOnIdle { nav.list.open(Route.EditAction("Leer")) }
            waitForIdle()
            touchIcon("Cerrar")
            waitForIdle()
            runOnIdle { assertNull(nav.route) }
            onNodeWithContentDescription("Cerrar").assertDoesNotExist()
        }
    }

    @Test fun anActionIsMarkedWhereItIsOpen() {
        sample()
        computer {
            touch("Meditar")
            touchIcon("Marcar como hecho")
            waitForIdle()
            shot("wide-marked")
            // It stays open, to take it back there.
            assertEquals<Route?>(Route.EditAction("Meditar"), nav.route)
            runOnIdle { assertTrue(store.data.agenda.today(store.today).done.any { it.action.id == "Meditar" }) }
            touchIcon("Deshacer")
            runOnIdle { assertTrue(store.data.agenda.today(store.today).done.none { it.action.id == "Meditar" }) }
            // The same for what is done only once.
            runOnIdle { nav.list.open(Route.EditAction("Maleta")) }
            waitForIdle()
            touchIcon("Marcar como hecho")
            waitForIdle()
            touchIcon("Deshacer")
            waitForIdle()
            runOnIdle { assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Maleta" }) }
        }
    }

    @Test fun tagsAreChosenWhileWritingSomethingDown() {
        sample()
        db.write { put(Tag("calle", "calle")); put(Tag("casera", "en casa")) }
        phone {
            runOnIdle { nav.open(Route.Capture()) }
            waitForIdle()
            onNode(hasSetTextAction()).performTextInput("Comprar pan")
            touch("calle")
            shot("capture-tags")
            touch("Guardar y escribir otra")
            // The next one begins without them, and what has a date takes them at once.
            onNode(hasSetTextAction()).performTextInput("Barrer")
            touch("en casa")
            touch("Hoy")
            touch("Guardar")
            waitForIdle()
            runOnIdle {
                val note = store.inbox.single { it.text == "Comprar pan" }
                assertEquals(setOf("calle"), note.tags.keys)
                assertEquals(setOf("casera"), store.data.actions.values.single { it.name == "Barrer" }.tags.keys)
                val (made, undo) = store.clarify(note, Clarified.ACTION)
                assertEquals(setOf("calle"), (store.data.actions.getValue(made!!.id)).tags.keys)
                undo()
                assertEquals(setOf("calle"), store.inbox.single { it.text == "Comprar pan" }.tags.keys)
            }
        }
    }

    @Test fun aRestTakesOnlyOneLine() {
        sample()
        computer {
            runOnIdle { store.rest(Rest.EVERYTHING, LocalDate(2026, 3, 16)) }
            waitForIdle()
            shot("wide-rest")
            onNodeWithText("Cambiar el descanso").assertDoesNotExist()
            onNode(hasText("En pausa ", substring = true)).performClick()
            waitForIdle()
            onNodeWithText("Meditar").performClick()
            waitForIdle()
            assertEquals<Route?>(Route.EditAction("Meditar"), nav.route)
            touch("Volver ya")
            waitForIdle()
            assertNull(store.resting)
        }
    }

    @Test fun whatIsNotForNowIsBehindButtons() {
        sample()
        db.write { put(daily("Ordenar fotos", Importance.IMPROVEMENT)) }
        computer {
            val name = store.titleOf(Group.IMPROVEMENT)
            onNodeWithText("Ordenar fotos").assertDoesNotExist()
            onNodeWithText(name).assertDoesNotExist()
            onNode(hasText("$name ", substring = true)).performClick()
            waitForIdle()
            onNodeWithText("Ordenar fotos").assertIsDisplayed()
            shot("wide-buttons")
            touch(name)
            waitForIdle()
            onNodeWithText("Ordenar fotos").assertDoesNotExist()
        }
    }

    @Test fun eachTab() {
        sample()
        computer {
            touch("Calendario")
            shot("wide-calendar")
            touch("Siguientes")
            shot("wide-next")
            touch("Bandeja")
            touch("Comprar un filtro para la cafetera")
            runOnIdle { assertEquals<Route?>(Route.Clarify("c1"), nav.route) }
            onNodeWithText("Tomar medidas").assertIsDisplayed()
            touch("Revisión")
            onNodeWithText("Estadísticas").assertIsDisplayed()
            shot("wide-review")
        }
    }

    @Test fun anAreaStaysAtTheLeftOfWhatIsOpenedFromIt() {
        sample()
        computer {
            touch("Hogar")
            waitForIdle()
            assertEquals<Route?>(Route.ShowPlace("casa"), nav.route)
            shot("wide-area")
            touch("Salud")
            waitForIdle()
            // From the menu one does not go back through what was there.
            touchIcon("Volver")
            waitForIdle()
            assertNull(nav.route)
            touchIcon("Ajustes")
            shot("wide-settings")
            runOnIdle { nav.list.open(Route.SettingsOf(SettingsPart.LOOK)) }
            shot("wide-settings-look")
            runOnIdle { nav.list.open(Route.SettingsOf(SettingsPart.DATA)); nav.back() }
            waitForIdle()
            assertEquals<Route?>(Route.Settings, nav.route)
        }
    }

    @Test fun whatIsNotSavedIsAskedAboutBeforeGoingElsewhere() {
        sample()
        computer {
            runOnIdle { nav.list.open(Route.EditRoutine("Leer")) }
            waitForIdle()
            shot("wide-routine")
            touch("Es algo que quiero evitar")
            touch("Hogar")
            onNodeWithText("Los cambios no se han guardado").assertIsDisplayed()
            shot("wide-asked")
            touch("Seguir aquí")
            waitForIdle()
            assertEquals<Route?>(Route.EditRoutine("Leer"), nav.route)
            // Having stayed, going back is only going back.
            runOnIdle { nav.back() }
            touch("Salir sin guardar")
            waitForIdle()
            assertNull(nav.route)
            runOnIdle { nav.list.open(Route.EditRoutine("Leer")) }
            touch("Es algo que quiero evitar")
            touch("Hogar")
            touch("Salir sin guardar")
            waitForIdle()
            assertEquals<Route?>(Route.ShowPlace("casa"), nav.route)
        }
    }

    @Test fun whatIsHalfWrittenIsStillThereWhenTheWindowChanges() {
        sample()
        var narrow by mutableStateOf(false)
        computer {
            // As the zoom does: with everything twice as large there is room for half.
            setContent { CompositionLocalProvider(LocalDensity provides Density(if (narrow) 2f else 1f)) { AppTheme(Look.DARK) { App(store, nav) } } }
            touch("Capturar")
            onNode(hasSetTextAction()).performTextInput("A medias")
            narrow = true
            waitForIdle()
            onNodeWithText("Meditar").assertDoesNotExist()
            onNodeWithText("A medias").assertIsDisplayed()
            // The menu, which is hidden now, has not come out.
            onNodeWithContentDescription("Ajustes").assertDoesNotExist()
            narrow = false
            waitForIdle()
            onNodeWithText("Meditar").assertIsDisplayed()
            onNodeWithText("A medias").assertIsDisplayed()
            touch("Guardar")
            // The menu that covers the screen does not stay when it becomes a panel.
            waitForIdle()
            narrow = true
            waitForIdle()
            shot("wide-turned")
            touchIcon("Más opciones")
            waitForIdle()
            assertTrue(nav.isMenuOpen)
            narrow = false
            waitForIdle()
            assertFalse(nav.isMenuOpen)
        }
    }

    @Test fun choosingADayShowsItAlsoWithSomethingOpen() {
        sample()
        db.write { put(Action("itv", "Pasar la ITV", start, due = LocalDate(2026, 3, 20))) }
        computer {
            touch("Calendario")
            onNodeWithText("Preparar la maleta").performClick()
            waitForIdle()
            assertEquals<Route?>(Route.EditAction("Maleta"), nav.route)
            onNode(hasContentDescription("20 de marzo", substring = true)).performClick()
            waitForIdle()
            assertNull(nav.route)
            onNodeWithText("Pasar la ITV").assertIsDisplayed()
        }
    }

    @Test fun theOtherButtonOfTheMouseShowsTheOptions() {
        sample()
        computer {
            onNodeWithText("Meditar").performMouseInput { rightClick() }
            waitForIdle()
            shot("wide-options")
            runOnIdle { assertTrue(store.data.agenda.today(store.today).pending.any { it.action.id == "Meditar" }) }
            touch("Ver detalle")
            runOnIdle { assertEquals<Route?>(Route.EditAction("Meditar"), nav.route) }
        }
    }

    @Test fun writingSomethingDownLeavesTheRestInSight() {
        sample()
        computer {
            touch("Capturar")
            shot("wide-capture")
            onNode(hasSetTextAction()).performTextInput("Una idea")
            onNodeWithText("Meditar").assertIsDisplayed()
            touch("Guardar")
            waitForIdle()
            assertNull(nav.route)
            runOnIdle { assertEquals(1, store.inbox.count { it.text == "Una idea" }) }
        }
    }

    @Test fun otherSizes() {
        sample()
        computer(960, 600, Look.LIGHT) {
            shot("tablet-small")
            onNodeWithText("Meditar").assertIsDisplayed()
            touch("Capturar")
            onNodeWithText("Meditar").assertDoesNotExist()
        }
        computer(800, 1280, Look.LIGHT) { shot("tablet-upright"); onNodeWithContentDescription("Más opciones").assertIsDisplayed() }
        computer(1280, 800, Look.INK, 1.5f) { shot("tablet-large-text") }
        computer(2560, 1300) { shot("wide-huge") }
    }

    @Test fun atTheStartThereIsNoMenuYet() = computer {
        onNodeWithContentDescription("Ajustes").assertDoesNotExist()
        shot("wide-start")
        runOnIdle { nav.open(Route.Capture()) }
        waitForIdle()
        onNodeWithContentDescription("Ajustes").assertDoesNotExist()
    }
}
