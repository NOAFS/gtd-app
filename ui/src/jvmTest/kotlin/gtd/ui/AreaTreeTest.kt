// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Goal
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Project
import gtd.core.Routine
import gtd.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class AreaTreeTest : PhoneTest() {
    private fun everything() {
        sample()
        db.write {
            put(Goal("correr", "Correr diez kilómetros", start, "salud"))
            put(Action("Regar", "Regar", start, place = "jardin"))
            put(Action("Podar", "Podar el limonero antes de que llegue la primavera y salgan los brotes", start, place = "jardin", status = mapOf(start to Status.PAUSED)))
        }
    }

    private fun texts(branches: List<Branch>, depth: Int = 0): List<String> =
        branches.flatMap { listOf("  ".repeat(depth) + "${it.kind ?: "-"} ${it.id} ${it.count}") + texts(it.inside, depth + 1) }

    @Test fun eachThingIsBelowTheOneItIsIn() {
        everything()
        assertEquals(
            listOf(
                "AREA salud 2", "  GOAL correr 0", "  ROUTINE Meditar 0", "  ROUTINE Ejercicio de fuerza 0",
                "AREA casa 4", "  PROJECT bano 2", "    ACTION Medidas 0", "    ACTION Presupuesto 0",
                "  AREA jardin 2", "    ACTION Regar 0", "    ACTION Podar 0",
            ),
            texts(db.snapshot.branches(time.date)).takeWhile { !it.startsWith("- ") }.map { it.trimEnd() },
        )
        val loose = db.snapshot.branches(time.date).last()
        assertEquals(listOf("viaje"), loose.inside.filter { it.kind == Kind.PROJECT }.map { it.id })
        assertTrue(loose.inside.any { it.id == "Maleta" })
    }

    @Test fun whatIsInAClosedAreaOrInACircleIsNotLost() {
        val closed = mapOf(start to Status.CLOSED)
        db.write {
            put(Area("a", "A", status = closed))
            put(Area("b", "B", parent = "a"))
            put(Project("p", "P", start, "a"))
            put(Project("q", "Q", start, "b", status = closed))
            put(Area("c", "C", parent = "d"))
            put(Area("d", "D", parent = "c"))
        }
        assertEquals(listOf("PROJECT p 0", "AREA b 0", "AREA c 0", "  AREA d 0"), texts(db.snapshot.branches(time.date)))
    }

    @Test fun theTreeIsFoldedHiddenAndOpened() {
        everything()
        phone {
            runOnIdle { nav.open(Route.Areas) }
            touchIcon("Más opciones")
            touch("Ver en árbol")
            shot("tree-lines")
            touchIcon("Plegar Hogar")
            waitForIdle()
            onNodeWithText("Jardín").assertDoesNotExist()
            touchIcon("Desplegar Hogar")
            touch("Proyecto")
            waitForIdle()
            onNodeWithText("Reformar el baño").assertDoesNotExist()
            onNodeWithText("Jardín").assertIsDisplayed()
            touch("Proyecto")
            touch("Plegar todo")
            shot("tree-folded")
            onNodeWithText("Meditar").assertDoesNotExist()
            touch("Abrir todo")
            touchIcon("Más opciones")
            touch("Quitar las líneas")
            shot("tree-plain")
            touchIcon("Más opciones")
            onNodeWithText("Poner las líneas").assertIsDisplayed()
            touch("Poner las líneas")
            for ((name, route) in listOf(
                "Meditar" to Route.EditAction("Meditar"), "Correr diez kilómetros" to Route.ShowGoal("correr"),
                "Jardín" to Route.ShowPlace("jardin"), "Reformar el baño" to Route.ShowPlace("bano"), "Sin sitio" to Route.Loose,
            )) {
                onNode(hasScrollAction()).performScrollToNode(hasText(name))
                touch(name)
                runOnIdle { assertEquals<Route?>(route, nav.route) }
                runOnIdle { nav.back() }
            }
        }
    }

    @Test fun theTreeInOtherLooks() {
        everything()
        phone(dark = true, fontScale = 2f) {
            store.changeLook(Look.DARK)
            runOnIdle { nav.open(Route.AreaTree) }
            shot("tree-dark-large")
        }
        phone(look = Look.INK, size = Size(1782f, 822f)) {
            store.changeLook(Look.INK)
            runOnIdle { nav.open(Route.AreaTree) }
            shot("tree-ink-low")
        }
        phone(look = Look.DARK, size = Size(720f, 1500f)) {
            store.changeLook(Look.DARK)
            runOnIdle { nav.open(Route.AreaTree) }
            shot("tree-dark-small")
        }
        phone(size = Size(1580f, 830f), density = 1f) {
            store.changeLook(Look.LIGHT)
            runOnIdle { nav.open(Route.AreaTree) }
            waitForIdle()
            runOnIdle { nav.list.open(Route.EditAction("Medidas")) }
            shot("tree-wide")
        }
    }

    @Test fun theStyleOfTheTreeIsChosenInSettings() {
        everything()
        for (dark in listOf(false, true)) phone(dark = dark) {
            store.changeLook(if (dark) Look.DARK else Look.LIGHT)
            for ((style, name) in listOf(TreeStyle.ONE to "Un solo color", TreeStyle.STRENGTH to "De más a menos fuerza", TreeStyle.BAR to "Barra a la izquierda", TreeStyle.EARTH to "Tonos tierra")) {
                runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
                onNodeWithText(name).performScrollTo()
                touch(name)
                if (style == TreeStyle.EARTH && !dark) shot("tree-style-settings")
                runOnIdle { assertEquals(style, store.treeStyle) }
                runOnIdle { nav.open(Route.AreaTree) }
                shot("tree-style-$style${if (dark) "-dark" else ""}")
            }
        }
        phone {
            store.changeLook(Look.LIGHT)
            store.changeAccent(Accent.BLUE)
            runOnIdle { nav.open(Route.AreaTree) }
            shot("tree-style-blue")
        }
    }

    @Test fun theCircleIsAtTheLeftOfTheName() {
        sample()
        val later = LocalDate(2026, 3, 20)
        db.write { put(daily("Pasear", Importance.IMPORTANT).copy(created = later, routine = mapOf(later to Routine(Cadence.Every(1, Period.DAY, later))))) }
        phone {
            runOnIdle { nav.open(Route.EditAction("Meditar")) }
            shot("action-circle")
            val circle = onNodeWithContentDescription("Marcar como hecho").getBoundsInRoot()
            val name = onNode(hasText("Meditar") and hasSetTextAction()).getBoundsInRoot()
            assertTrue(circle.right <= name.left && circle.top < name.bottom && circle.bottom > name.top)
            // With nothing to mark on this day, the name takes all the width.
            runOnIdle { nav.open(Route.EditAction("Pasear")) }
            shot("action-no-circle")
            onNodeWithContentDescription("Marcar como hecho").assertDoesNotExist()
        }
    }
}
