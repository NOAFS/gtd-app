// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Goal
import gtd.core.Horizon
import gtd.core.Importance
import gtd.core.Milestone
import gtd.core.Outcome
import gtd.core.Period
import gtd.core.Plan
import gtd.core.Project
import gtd.core.Routine
import gtd.core.VariantRule
import gtd.core.Variants
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

/** The pictures of the listing in the stores, in the two languages and with invented things. */
@OptIn(ExperimentalTestApi::class)
class ListingTest : PhoneTest() {
    @AfterTest fun backToSpanish() { Language.isSpanish = true }

    @Test fun inSpanish() = pictures("es-ES")

    @Test fun inEnglish() {
        Language.isSpanish = false
        pictures("en-US")
    }

    private fun example() = db.write {
        put(Area("health", t("Salud", "Health"), direction = t("Tener energía para lo que me gusta", "Energy for what I enjoy"), order = 1.0))
        put(Area("home", t("Casa", "Home"), order = 2.0))
        put(Area("garden", t("Jardín", "Garden"), parent = "home", order = 3.0))
        put(Area("learn", t("Aprender", "Learning"), order = 4.0))
        put(Project("bath", t("Reformar el baño", "Renovate the bathroom"), start, "home"))
        put(Project("trip", t("Viaje a Lisboa", "Trip to Lisbon"), start, order = 2.0))
        put(Goal("guitar", t("Tocar la guitarra con amigos", "Play the guitar with friends"), start, "learn", milestones = mapOf("m" to Milestone(
            t("Tres canciones enteras", "Three whole songs"), start, t("Tocarlas sin parar", "Playing them without stopping"), 90, checkOn = LocalDate(2026, 6, 30),
        ))))
        put(daily(t("Meditar", "Meditate"), Importance.ESSENTIAL) { copy(minutes = 15, place = "health") })
        put(daily(t("Ejercicio de fuerza", "Strength training"), Importance.ESSENTIAL) {
            copy(minutes = 40, place = "health", variants = Variants(listOf(t("piernas", "legs"), t("brazos", "arms")), VariantRule.InOrder))
        })
        put(daily(t("Leer", "Read"), Importance.ESSENTIAL) { copy(minutes = 20, place = "learn") })
        put(daily(t("Practicar guitarra", "Practise the guitar"), Importance.IMPORTANT) { copy(minutes = 15, place = "learn", goals = mapOf("guitar" to true)) })
        put(daily(t("Regar las plantas", "Water the plants"), Importance.IMPORTANT) { copy(minutes = 5, place = "garden") })
        put(Action("bill", t("Pagar el recibo del agua", "Pay the water bill"), start, Importance.ESSENTIAL, due = LocalDate(2026, 3, 11), minutes = 5, place = "home"))
        put(Action("sizes", t("Tomar medidas del baño", "Measure the bathroom"), start, Importance.IMPORTANT, place = "bath", minutes = 10))
        put(Action("tiles", t("Elegir los azulejos", "Choose the tiles"), start, Importance.IMPORTANT, place = "bath", minutes = 30))
        put(Action("train", t("Comprar los billetes", "Buy the tickets"), start, Importance.IMPORTANT, place = "trip", minutes = 15))
        put(Action("seeds", t("Pedir semillas de tomate", "Order tomato seeds"), start, place = "garden", minutes = 5))
        put(Action("hair", t("Pedir cita en la peluquería", "Book a haircut"), start, minutes = 5))
        put(Action("dentist", t("Dentista", "Dentist"), start, due = LocalDate(2026, 3, 13), time = LocalTime(17, 30), place = "health"))
        put(Action("rent", t("Pagar el alquiler", "Pay the rent"), start, place = "home", routine = mapOf(start to Routine(Cadence.Every(1, Period.MONTH, LocalDate(2026, 3, 16))))))
        put(Plan(Plan.idOf(Horizon.WEEK, LocalDate(2026, 3, 9)), mapOf(
            "a" to Outcome(t("Dejar el baño decidido", "Have the bathroom decided")), "b" to Outcome(t("Billetes comprados", "Tickets bought"), 1.0),
        )))
    }

    /** From the first day until the one that is seen, as somebody who does most things. */
    private fun live() {
        store = AppStore(db) { time }
        for (day in 2..10) {
            time = LocalDateTime(2026, 3, day, 20, 0)
            store.refreshDay()
            store.data.agenda.today(store.today).pending.filterIndexed { i, _ -> (i + day) % 4 != 0 }
                .filter { it.action.isRoutine }.forEach { store.complete(it) }
        }
        time = LocalDateTime(2026, 3, 11, 9, 0)
        store.refreshDay()
        store.complete(store.data.agenda.today(store.today).pending.first { it.action.id == t("Meditar", "Meditate") })
    }

    private fun pictures(language: String) {
        example()
        live()
        screen(Look.LIGHT) {
            shot("listing-$language-1")
            runOnIdle { nav.open(Tab.NEXT) }
            shot("listing-$language-2")
            runOnIdle { nav.open(Route.Areas) }
            shot("listing-$language-3")
            runOnIdle { nav.open(Route.Capture()) }
            onNode(hasSetTextAction()).performTextInput(t("Comprar cuerdas para la guitarra", "Buy strings for the guitar"))
            shot("listing-$language-4")
            runOnIdle { nav.back() }
            runOnIdle { nav.open(Route.ShowGoal("guitar")) }
            shot("listing-$language-5")
            runOnIdle { nav.back() }
            runOnIdle { nav.open(Route.Stats) }
            shot("listing-$language-6")
        }
        screen(Look.DARK) { shot("listing-$language-7") }
    }

    private fun screen(look: Look, test: ComposeUiTest.() -> Unit) =
        // The proportions that the stores ask for.
        runSkikoComposeUiTest(size = Size(1080f, 1920f), density = Density(2.6f)) {
            nav = Navigator()
            setContent { AppTheme(look, store.accent) { App(store, nav, Platform.None) } }
            test()
        }
}
