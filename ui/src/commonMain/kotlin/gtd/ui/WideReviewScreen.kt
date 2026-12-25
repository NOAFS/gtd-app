// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import gtd.core.Area
import gtd.core.Horizon
import gtd.core.Review
import gtd.core.Status
import gtd.core.tree

private enum class WideStep { LOOK_BACK, DIRECTIONS, GOALS, PLAN }

/** The review of a month or a year, which goes on from the weekly one. */
@Composable
fun WideReviewScreen(ui: Ui, horizon: Horizon) {
    val store = ui.store
    val review = remember(store.data, store.today) { store.review }
    val start = review.closing(horizon)
    val steps = WideStep.entries.filter { it != WideStep.DIRECTIONS || horizon == Horizon.YEAR }
        .filter { it != WideStep.GOALS || review.goals.isNotEmpty() }
    val at = store.reviewStep(horizon).coerceIn(steps.indices)
    LaunchedEffect(review.isDone(horizon)) { if (review.isDone(horizon)) ui.nav.back() }

    val question = when (steps[at]) {
        WideStep.LOOK_BACK -> t("¿Qué ha pasado?", "What happened?")
        WideStep.DIRECTIONS -> t("¿Vas hacia donde quieres?", "Are you going where you want?")
        WideStep.GOALS -> t("¿Te acercas a tus metas?", "Are you getting closer to your milestones?")
        WideStep.PLAN -> nameOf(horizon, horizon.next(start)).replaceFirstChar { it.uppercase() }
    }
    QuestionPage(
        ui, t("Revisión de ", "Review of ") + nameOf(horizon, start), question, at, steps.size,
        buttons = {
            if (at < steps.lastIndex) {
                MainButton(t("Siguiente", "Next")) { store.goToReviewStep(horizon, at + 1) }
            } else {
                MainButton(t("Terminar", "Finish")) {
                    store.save(store.plan(start, horizon).copy(reviewed = store.today))
                    store.goToReviewStep(horizon, 0)
                    ui.say(t("Revisión terminada", "Review finished"))
                }
            }
            if (at > 0) QuietButton(t("Paso anterior", "Previous step")) { store.goToReviewStep(horizon, at - 1) }
        },
    ) {
        when (steps[at]) {
            WideStep.LOOK_BACK -> LookBack(ui, review, horizon)
            WideStep.DIRECTIONS -> Directions(ui)
            WideStep.GOALS -> Goals(ui, review, horizon)
            WideStep.PLAN -> PlanNext(ui, review, horizon)
        }
    }
}

@Composable
private fun Directions(ui: Ui) {
    val store = ui.store
    SavedText(store.data.settings.direction, t("Mi dirección general", "My general direction"), { text ->
        store.save(store.data.settings.copy(direction = text))
    })
    for (area in store.data.tree(withProjects = false).map { it.place }.filterIsInstance<Area>()) key(area.id) {
        SavedText(area.direction, area.name, { text -> store.data.areas[area.id]?.let { store.save(it.copy(direction = text)) } })
    }
    Hint(t("Una frase por área. Puede quedarse vacía.", "One sentence for each area. It can stay empty."))
}

@Composable
private fun Goals(ui: Ui, review: Review, horizon: Horizon) {
    val store = ui.store
    val start = review.closing(horizon)
    for (goal in review.goals) key(goal.id) {
        GroupHeader(goal.name, null)
        val current = goal.current
        if (current != null) {
            val day = current.value.checkOn
            Hint(current.value.text + if (day == null) "" else t("\nSe comprueba: ", "\nTo be checked: ") + relativeDate(day, store.today))
        } else {
            Hint(t("Sin una meta en marcha", "With no milestone under way"))
        }
        val (times, things) = review.helped(goal, start, horizon.end(start))
        Hint(
            if (times == 0) t("No consta nada que lo haya movido.", "Nothing is recorded as having moved it.")
            else t("Hiciste $times veces algo que ayuda, con $things acciones distintas.", "You did something that helps $times times, with $things different actions."),
        )
        SavedText(goal.note, t("Cómo va", "How it is going"), { text ->
            store.data.goals[goal.id]?.let { store.save(it.copy(note = text, noteDate = store.today)) }
        })
        QuietButton(if (current == null) t("Concretar", "Make it concrete") else t("Ver la meta", "See the milestone")) {
            ui.nav.open(if (current == null) Route.Concretize(goal.id) else Route.ShowGoal(goal.id))
        }
        Decisions(ui, goal, Status.PAUSED, Status.CLOSED)
    }
}
