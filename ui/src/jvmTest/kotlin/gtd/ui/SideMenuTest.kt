// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import gtd.core.Action
import gtd.core.Area
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SideMenuTest : PhoneTest() {
    @Test fun theMenuHasTheAreasFromAnyTab() {
        sample()
        phone {
            onNodeWithText("Jardín").assertDoesNotExist()
            for (tab in Tab.entries) {
                runOnIdle { nav.open(tab) }
                touchIcon("Más opciones")
                onNodeWithText("Jardín").assertExists()
                shot("menu-$tab")
                // Going back closes it and stays in the tab.
                runOnIdle { assertTrue(nav.canGoBack); nav.back() }
                waitForIdle()
                assertEquals(tab to null, nav.tab to nav.route)
                onNodeWithText("Jardín").assertDoesNotExist()
            }
            touchIcon("Más opciones")
            touch("Hogar")
            runOnIdle { assertEquals<Route?>(Route.ShowPlace("casa"), nav.route); nav.back() }
            waitForIdle()
            assertFalse(nav.isMenuOpen)
        }
    }

    @Test fun touchingBesideTheMenuClosesIt() {
        sample()
        phone {
            touchIcon("Más opciones")
            waitForIdle()
            onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(width - 20f, height / 2f)) }
            waitForIdle()
            assertFalse(nav.isMenuOpen)
            // And it opens again.
            touchIcon("Más opciones")
            onNodeWithText("Hogar").assertExists()
            touch("Descansar")
            waitForIdle()
            onNodeWithText("Hogar").assertDoesNotExist()
            assertNull(nav.route)
        }
    }

    @Test fun whatIsBelowTheAreasIsAlwaysInSight() {
        sample()
        db.write { for (n in 1..20) put(Area("area$n", "Área $n", order = 100.0 + n)) }
        phone {
            touchIcon("Más opciones")
            for (one in listOf("Buscar", "Descansar", "Ajustes")) onNodeWithText(one).assertIsDisplayed()
            shot("menu-many")
            onNodeWithText("Área 20").assertIsNotDisplayed()
            onNodeWithText("Área 20").performScrollTo().assertIsDisplayed()
            onNodeWithText("Ajustes").assertIsDisplayed()
            // Folded, it stays so the next time.
            touchIcon("Plegar las áreas")
            onNodeWithText("Hogar").assertDoesNotExist()
            shot("menu-folded")
            runOnIdle { nav.back() }
            waitForIdle()
            touchIcon("Más opciones")
            onNodeWithText("Hogar").assertDoesNotExist()
            touchIcon("Desplegar las áreas")
            onNodeWithText("Hogar").assertIsDisplayed()
            touch("Áreas")
            runOnIdle { assertEquals<Route?>(Route.Areas, nav.route) }
        }
    }

    @Test fun eachAreaCanBeFoldedAndThenCountsWhatIsInside() {
        sample()
        db.write {
            put(Area("huerto", "Huerto", parent = "jardin", order = 1.0))
            put(Action("Regar", "Regar el huerto", start, place = "huerto"))
            put(Action("Podar", "Podar el seto", start, place = "jardin"))
        }
        phone {
            touchIcon("Más opciones")
            onNodeWithText("Huerto").assertIsDisplayed()
            onNodeWithContentDescription("Plegar Salud").assertDoesNotExist()
            shot("menu-blocks")
            touchIcon("Plegar Hogar")
            for (name in listOf("Jardín", "Huerto")) onNodeWithText(name).assertDoesNotExist()
            shot("menu-blocks-folded")
            onNode(hasText("Hogar") and hasText("3")).assertExists()
            // Also the next time, and each one by itself.
            runOnIdle { nav.back() }
            waitForIdle()
            touchIcon("Más opciones")
            touchIcon("Desplegar Hogar")
            touchIcon("Plegar Jardín")
            onNodeWithText("Huerto").assertDoesNotExist()
            onNode(hasText("Jardín") and hasText("2")).assertExists()
            touch("Jardín")
            runOnIdle { assertEquals<Route?>(Route.ShowPlace("jardin"), nav.route) }
        }
    }

    @Test fun someAreasCanBeHiddenFromTheMenu() {
        sample()
        db.write {
            put(Area("huerto", "Huerto", parent = "jardin", order = 1.0))
            put(Action("Regar", "Regar el huerto", start, place = "huerto"))
            put(Action("Podar", "Podar el seto", start, place = "jardin"))
        }
        phone {
            touchIcon("Más opciones")
            shot("menu-eye")
            touchIcon("Elegir las áreas a la vista")
            touch("Huerto")
            touch("Salud")
            shot("menu-choosing")
            touch("Listo")
            for (name in listOf("Huerto", "Salud")) onNodeWithText(name).assertDoesNotExist()
            shot("menu-chosen")
            // What is hidden does not count above, not even folded.
            touchIcon("Plegar Hogar")
            onNode(hasText("Hogar") and hasText("2")).assertExists()
            touchIcon("Desplegar Hogar")
            // The next time it is still so, and an area hides those inside it.
            runOnIdle { nav.back() }
            waitForIdle()
            touchIcon("Más opciones")
            onNodeWithText("Salud").assertDoesNotExist()
            touchIcon("Elegir las áreas a la vista")
            touch("Hogar")
            onNodeWithText("Jardín").assertIsOff().assertIsNotEnabled()
            touch("Salud")
            touch("Listo")
            for (name in listOf("Hogar", "Jardín")) onNodeWithText(name).assertDoesNotExist()
            onNodeWithText("Salud").assertIsDisplayed()
            // They are only out of the menu.
            touch("Áreas")
            onNodeWithText("Jardín").assertExists()
        }
    }

    @Test fun aMinimumDayFromAnotherTabIsForToday() {
        sample()
        phone {
            runOnIdle { nav.open(Tab.NEXT) }
            touchIcon("Más opciones")
            touch("Descansar")
            touch("Día mínimo")
            runOnIdle { assertTrue(store.isMinimum(store.today)) }
            touchIcon("Más opciones")
            touch("Descansar")
            touch("Volver al día normal")
            runOnIdle { assertFalse(store.isMinimum(store.today)) }
        }
    }

    @Test fun theMenuWithLargeText() {
        sample()
        phone(fontScale = 1.8f, look = Look.INK) {
            touchIcon("Más opciones")
            shot("menu-large")
        }
    }
}
