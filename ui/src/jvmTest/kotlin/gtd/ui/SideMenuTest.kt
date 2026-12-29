// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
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
                // What is only for the day is only there.
                if (tab == Tab.TODAY) onNodeWithText("Día mínimo").assertExists() else onNodeWithText("Día mínimo").assertDoesNotExist()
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
            onNodeWithText("Nueva área").assertExists()
            touch("Descansar hasta…")
            waitForIdle()
            onNodeWithText("Hogar").assertDoesNotExist()
            assertNull(nav.route)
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
