// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Entity
import gtd.core.Outcome
import gtd.core.Horizon
import gtd.core.Plan
import gtd.core.Reason
import gtd.core.Review
import gtd.core.Status
import gtd.core.log.Snapshot
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.plus
import gtd.core.Agenda

internal fun AppStore.plan(start: LocalDate, horizon: Horizon = Horizon.WEEK) = Plan.idOf(horizon, start).let { data.plans[it] ?: Plan(it) }

/** «marzo» or «2026». */
internal fun nameOf(horizon: Horizon, start: LocalDate): String = when (horizon) {
    Horizon.WEEK -> t("semana del ${shortDate(start)}", "week of ${shortDate(start)}")
    Horizon.MONTH -> monthName(start.month.number)
    Horizon.YEAR -> "${start.year}"
}

/** The plan of the week and the way into the review. */
@Composable
fun ReviewScreen(ui: Ui) {
    val store = ui.store
    val review = remember(store.data, store.today) { store.review }
    val plan = store.plan(review.currentWeek)
    Blocks(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
        ScreenTitle(nameOf(Tab.REVIEW))
        // The month and the year go on from the weekly review, so they are offered once it is done.
        val wider = listOf(Horizon.MONTH, Horizon.YEAR).firstOrNull(review::isDue)
        if (!review.isDone && review.isLate && !review.isDue(Horizon.WEEK)) {
            val day = dayName(store.data.settings.reviewDay)
            Hint(t("La primera revisión toca el $day, cuando haya una semana que mirar.", "The first review is on $day, once there is a week to look at."))
        } else if (!review.isDone) {
            Hint(
                t(
                    "Unos 20 minutos para mirar cómo ha ido la semana y preparar la siguiente. Puedes dejarla a medias.",
                    "About 20 minutes to look at how the week went and prepare the next one. You can leave it halfway.",
                ),
            )
            MainButton(
                if (store.reviewStep(Horizon.WEEK) > 0) t("Seguir la revisión", "Continue the review") else t("Empezar la revisión", "Start the review"),
            ) { ui.nav.open(Route.WeeklyReview) }
        } else {
            Hint(t("La revisión de esta semana está hecha.", "This week's review is done."))
        }
        if (review.canBeEarly) {
            QuietButton(t("Adelantar la revisión a hoy", "Do the review today")) {
                store.bringReviewForward()
                ui.nav.open(Route.WeeklyReview)
            }
        }
        if (wider != null) {
            val name = nameOf(wider, review.closing(wider))
            val open = { ui.nav.open(Route.WideReview(wider)) }
            if (review.isDone) MainButton(t("Seguir con la revisión de $name", "Go on with the review of $name"), onClick = open)
            else QuietButton(t("Revisión de $name", "Review of $name"), open)
        }
        GroupHeader(t("Resultados de la semana", "Outcomes of the week"), null)
        Outcomes(ui, plan)
        for (horizon in listOf(Horizon.MONTH, Horizon.YEAR)) {
            // Until the period is closed, its plan is the one of the next.
            val start = horizon.next(review.closing(horizon))
            val wide = store.plan(start, horizon)
            if (wide.outcomes.isEmpty()) continue
            GroupHeader(t("Resultados de ", "Outcomes of ") + nameOf(horizon, start), null)
            Outcomes(ui, wide, canAdd = false)
        }
        NewBlock()
        OptionRow(t("Estadísticas", "Statistics")) { ui.nav.open(Route.Stats) }
        if (store.data.settings.attributes) OptionRow(t("Atributos", "Attributes")) { ui.nav.open(Route.Attributes) }
        if (store.data.settings.coins) OptionRow(t("Recompensas", "Rewards")) { ui.nav.open(Route.Prizes) }
        val learned = store.plan(if (review.isDone) review.closingWeek else review.closingWeek.minusWeek()).learned
        if (learned.isNotBlank()) {
            GroupHeader(t("Lo que aprendiste", "What you learned"), null)
            Hint(learned)
        }
    }
}

private fun LocalDate.minusWeek() = plus(-7, DateTimeUnit.DAY)

/** The outcomes of a plan, to tick, remove and add. */
@Composable
internal fun Outcomes(ui: Ui, plan: Plan, canAdd: Boolean = true) {
    val store = ui.store
    val outcomes = plan.outcomes.entries.sortedWith(compareBy({ it.value.order }, { it.key }))
    fun save(outcomes: Map<String, Outcome>) = store.save(plan.copy(outcomes = outcomes))
    for ((id, outcome) in outcomes) {
        ActionRow(
            outcome.text, null, outcome.achieved == true,
            onClick = { save(plan.outcomes + (id to outcome.copy(achieved = if (outcome.achieved == true) null else true))) },
            onLongClick = { ui.offerUndo(t("Resultado quitado", "Outcome removed"), save(plan.outcomes - id)) },
            longClickLabel = t("Quitar", "Remove"),
        )
    }
    if (canAdd && outcomes.size < store.data.settings.outcomesPerPlan) {
        AddField(t("Qué quieres haber conseguido", "What you want to have achieved")) { text ->
            val order = (plan.outcomes.values.maxOfOrNull { it.order } ?: 0.0) + 1
            save(plan.outcomes + (Database.newId() to Outcome(text, order)))
        }
    }
}

private enum class Step { LAST_WEEK, INBOX, STALLED, DRAGGING, WAITING, AREAS, HABITS, NEXT_WEEK }

private fun titleOf(step: Step, isLate: Boolean) = when (step) {
    Step.LAST_WEEK -> if (isLate) t("La semana pasada", "Last week") else t("La semana que termina", "The week that ends")
    Step.INBOX -> t("Bandeja", "Inbox")
    Step.STALLED -> t("Proyectos parados", "Stalled projects")
    Step.DRAGGING -> t("Tareas que se alargan", "Tasks that take long")
    Step.WAITING -> t("A la espera", "Waiting")
    Step.AREAS -> t("Áreas sin movimiento", "Quiet areas")
    Step.HABITS -> t("Hábitos que no salen", "Habits that are not working")
    Step.NEXT_WEEK -> if (isLate) t("Esta semana", "This week") else t("La semana que viene", "The week that comes")
}

private fun isEmpty(step: Step, store: AppStore, review: Review) = when (step) {
    Step.LAST_WEEK, Step.NEXT_WEEK -> false
    Step.INBOX -> store.waiting == 0
    Step.STALLED -> review.stalled.isEmpty()
    Step.DRAGGING -> review.dragging.isEmpty()
    Step.WAITING -> review.waiting.isEmpty() && review.waitingProjects.isEmpty()
    Step.AREAS -> review.quietAreas.isEmpty()
    Step.HABITS -> review.struggling.isEmpty()
}

/** The review, one question at a time. Steps with nothing to decide are skipped. */
@Composable
fun WeeklyReviewScreen(ui: Ui) {
    val store = ui.store
    val review = remember(store.data, store.today) { store.review }
    val step = Step.entries[store.reviewStep(Horizon.WEEK).coerceIn(Step.entries.indices)]

    fun goOn() {
        var next = store.reviewStep(Horizon.WEEK) + 1
        while (next < Step.entries.lastIndex && isEmpty(Step.entries[next], store, review)) next++
        store.goToReviewStep(Horizon.WEEK, next)
    }
    // Another phone may have finished it meanwhile.
    LaunchedEffect(review.isDone) { if (review.isDone) ui.nav.back() }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(ui, t("Revisión semanal", "Weekly review"))
        LinearProgressIndicator({ (step.ordinal + 1f) / Step.entries.size }, Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        Blocks(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                titleOf(step, review.isLate),
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            when (step) {
                Step.LAST_WEEK -> LookBack(ui, review, Horizon.WEEK)
                Step.INBOX -> Clarify(ui)
                Step.STALLED -> Stalled(ui, review)
                Step.DRAGGING -> Dragging(ui, review)
                Step.WAITING -> Waiting(ui, review)
                Step.AREAS -> QuietAreas(ui, review)
                Step.HABITS -> Habits(ui, review)
                Step.NEXT_WEEK -> NextWeek(ui, review)
            }
        }
        if (step != Step.NEXT_WEEK) {
            MainButton(t("Siguiente", "Next"), onClick = ::goOn)
        } else {
            MainButton(t("Terminar", "Finish")) {
                val plan = store.plan(review.closingWeek)
                store.save(plan.copy(reviewed = store.today))
                store.goToReviewStep(Horizon.WEEK, 0)
                ui.say(t("Revisión terminada", "Review finished"))
            }
        }
        val at = store.reviewStep(Horizon.WEEK)
        if (at > 0) QuietButton(t("Paso anterior", "Previous step")) { store.goToReviewStep(Horizon.WEEK, at - 1) }
    }
}

@Composable
internal fun LookBack(ui: Ui, review: Review, horizon: Horizon) {
    val store = ui.store
    val start = review.closing(horizon)
    val plan = store.plan(start, horizon)
    if (plan.outcomes.isEmpty()) Hint(t("No había un plan.", "There was no plan."))
    for ((id, outcome) in plan.outcomes.entries.sortedBy { it.value.order }) {
        fun save(new: Outcome) = store.save(plan.copy(outcomes = plan.outcomes + (id to new)))
        GroupHeader(outcome.text, null)
        Choices(
            listOf(true to t("Ha salido", "It worked out"), false to t("No ha salido", "It did not")),
            { it == outcome.achieved }, { save(outcome.copy(achieved = it, reason = outcome.reason.takeIf { _ -> !it })) },
        )
        if (outcome.achieved == false) {
            Hint(t("¿Por qué?", "Why?"))
            Choices(Reason.entries.map { it to nameOf(it) }, { it == outcome.reason }) { save(outcome.copy(reason = it)) }
        }
    }
    val finished = review.finished(start, horizon.end(start))
    if (finished.isNotEmpty()) {
        GroupHeader(t("Lo que terminaste", "What you finished"), "${finished.size}")
        Hint(finished.take(MANY).joinToString("\n") { it.name })
        if (finished.size > MANY) Hint(t("y ${finished.size - MANY} más", "and ${finished.size - MANY} more"))
    }
    val lessons = review.lessons(horizon)
    if (lessons.isNotEmpty()) {
        GroupHeader(t("Lo que fuiste aprendiendo", "What you learned along the way"), null)
        for ((_, text) in lessons) Hint("«$text»")
    }
    GroupHeader(t("¿Qué has aprendido?", "What did you learn?"), null)
    SavedText(plan.learned, t("Una frase, si quieres", "One sentence, if you like"), { text ->
        store.save(store.plan(start, horizon).copy(learned = text))
    })
}

@Composable
private fun Stalled(ui: Ui, review: Review) {
    val store = ui.store
    Hint(t("Están activos, pero no tienen ninguna acción que hacer.", "They are active, but there is nothing to do in them."))
    for (project in review.stalled) {
        GroupHeader(project.name, null)
        AddField(t("Siguiente acción", "Next action")) { store.save(store.newAction(it, project.id)) }
        Decisions(ui, project, Status.WAITING, Status.PAUSED, Status.CLOSED)
    }
    if (review.stalled.isEmpty()) AllClear()
}

@Composable
private fun Dragging(ui: Ui, review: Review) {
    val store = ui.store
    Hint(
        t(
            "Has avanzado en ellas varios días y siguen abiertas. Ayuda tener claro qué es lo próximo, o partirlas en algo que se termine.",
            "They have advanced for several days and are still open. It helps to be clear about what comes next, or to split them into something that finishes.",
        ),
    )
    for (action in review.dragging) {
        var next by remember(action.id) { mutableStateOf<String?>(null) }
        GroupHeader(action.name, null)
        next?.let { Hint(t("Apuntado en Siguientes: ", "Noted in Next: ") + it) }
        AddField(t("¿Cuál es el siguiente paso concreto?", "What is the next concrete step?")) {
            store.save(store.newAction(it, action.place).copy(importance = action.importance))
            next = it
        }
        Decisions(ui, action, Status.WAITING, Status.PAUSED)
    }
    if (review.dragging.isEmpty()) AllClear()
}

@Composable
private fun Waiting(ui: Ui, review: Review) {
    val store = ui.store
    for (action in review.waiting) {
        GroupHeader(action.name, null)
        Hint(
            listOfNotNull(action.waitingFor.ifBlank { null }, review.waitingSince(action)?.let { since(it, store.today) }).joinToString(" · "),
        )
        QuietButton(t("Reclamar", "Ask again")) {
            val ask = store.newAction(t("Reclamar: ", "Ask again: ") + action.name, action.place).copy(due = store.today)
            ui.offerUndo(t("Está en Hoy", "It is in Today"), store.save(ask))
        }
        Decisions(ui, action, Status.ACTIVE, Status.CLOSED)
    }
    for (project in review.waitingProjects) {
        GroupHeader(project.name, null)
        Decisions(ui, project, Status.ACTIVE, Status.PAUSED, Status.CLOSED)
    }
    if (review.waiting.isEmpty() && review.waitingProjects.isEmpty()) AllClear()
}

@Composable
private fun QuietAreas(ui: Ui, review: Review) {
    val store = ui.store
    Hint(t("No hay nada en marcha en ellas. Puede estar bien así.", "Nothing is moving in them. That may be fine."))
    for (area in review.quietAreas) {
        GroupHeader(area.name, null)
        if (area.direction.isNotBlank()) Hint(area.direction)
        AddField(t("Añadir una acción", "Add an action")) { store.save(store.newAction(it, area.id)) }
        Decisions(ui, area, Status.PAUSED)
    }
}

@Composable
private fun Habits(ui: Ui, review: Review) {
    for (one in review.struggling) {
        GroupHeader(one.action.name, null)
        Hint(nameOf(one.consistency))
        QuietButton(t("Hacerlo más fácil", "Make it easier")) { ui.nav.open(Route.EditRoutine(one.action.id)) }
        Decisions(ui, one.action, Status.PAUSED, Status.CLOSED)
    }
    if (review.struggling.isEmpty()) AllClear()
}

@Composable
private fun NextWeek(ui: Ui, review: Review) {
    val store = ui.store
    PlanNext(ui, review, Horizon.WEEK)
    if (store.data.settings.taskOfTheDay) Candidates(ui, store.plan(review.nextWeek))
    val loads = (0..6).map { review.load(review.nextWeek.plus(it, DateTimeUnit.DAY)) }
    val busy = loads.filter { it.isTooMuch }
    if (busy.isNotEmpty()) GroupHeader(t("Días que no caben", "Days that do not fit"), null)
    for (load in busy) {
        Hint(
            t("${longDate(load.day)}: ${duration(load.minutes)} de ${duration(load.limit!!)}", "${longDate(load.day)}: ${duration(load.minutes)} of ${duration(load.limit!!)}") +
                if (load.withoutEstimate > 0) t(", y ${load.withoutEstimate} sin estimar", ", and ${load.withoutEstimate} not estimated") else "",
        )
    }
    val dated = store.data.actions.values
        .filter { Agenda.isOpen(it, store.data.records) && it.due != null && it.due!! in review.nextWeek..review.nextWeek.plus(6, DateTimeUnit.DAY) }.sortedBy { it.due }
    if (dated.isNotEmpty()) {
        GroupHeader(t("Con fecha", "With a date"), "${dated.size}")
        Hint(dated.joinToString("\n") { "${tinyDate(it.due!!)} · ${it.name}" })
    }
}

/** What the person would like to get to, for Today to offer it first as the task of the day. */
@Composable
private fun Candidates(ui: Ui, plan: Plan) {
    val store = ui.store
    val data = store.data
    var isChoosing by remember { mutableStateOf(false) }
    val chosen = data.candidates(plan)
    val others = data.agenda.next(store.today).filter { it.id !in plan.candidates }
    if (chosen.isEmpty() && others.isEmpty()) return
    fun save(id: String, on: Boolean) {
        val now = store.plan(LocalDate.parse(plan.id.removePrefix("week-")))
        store.save(now.copy(candidates = if (on) now.candidates + (id to true) else now.candidates - id))
    }
    GroupHeader(t("Tareas candidatas", "Candidate tasks"), "${chosen.size}")
    if (chosen.isEmpty()) Hint(t("Las que elijas serán las primeras cuando busques tu tarea del día.", "Those you choose come first when you look for your task of the day."))
    else Hint(chosen.joinToString("\n") { it.name })
    QuietButton(t("Elegir candidatas", "Choose candidates")) { isChoosing = true }
    if (isChoosing) {
        // The order stays while one chooses.
        val list = remember { (chosen + others).take(MANY_TASKS) }
        ListDialog(t("Tareas candidatas", "Candidate tasks"), { isChoosing = false }, closeText = t("Listo", "Done")) {
            for (action in list) SwitchRow(action.name, null, action.id in plan.candidates) { save(action.id, it) }
        }
    }
}

/** Those of [plan] that are still to be done. */
internal fun Snapshot.candidates(plan: Plan): List<Action> =
    plan.candidates.keys.mapNotNull { actions[it] }.filter { !it.isRoutine && Agenda.isOpen(it, records) }.sortedWith(compareBy({ it.importance }, { it.order }, { it.id }))

private const val MANY = 30

/** The plan of the next period, with what helps to make it: what was learned, the wider plan and what was left. */
@Composable
internal fun PlanNext(ui: Ui, review: Review, horizon: Horizon) {
    val store = ui.store
    val closing = store.plan(review.closing(horizon), horizon)
    val start = horizon.next(review.closing(horizon))
    val plan = store.plan(start, horizon)
    if (closing.learned.isNotBlank()) Hint("«${closing.learned}»")
    review.pattern(horizon)?.let { pattern ->
        val planned = number(round(pattern.planned))
        val achieved = number(round(pattern.achieved))
        if (planned != achieved) {
            Hint(t("Sueles planear $planned resultados y salen $achieved.", "You usually plan $planned outcomes and $achieved work out."))
        }
        pattern.reason?.let {
            Hint(t("Cuando algo no sale, casi siempre es por esto: ", "When something does not work out, it is almost always this: ") + nameOf(it).lowercase() + ".")
        }
    }
    GroupHeader(t("Qué quieres haber conseguido", "What you want to have achieved"), null)
    Outcomes(ui, plan)

    fun add(outcome: Outcome) = store.save(plan.copy(outcomes = plan.outcomes + (Database.newId() to outcome.copy(order = plan.outcomes.size + 1.0))))
    val texts = plan.outcomes.values.map { it.text }
    if (plan.outcomes.size >= store.data.settings.outcomesPerPlan) return
    for (outcome in closing.outcomes.values.filter { it.achieved == false && it.text !in texts }) {
        QuietButton(t("Repetir: ", "Repeat: ") + outcome.text) { add(Outcome(outcome.text)) }
    }
    val wider = Horizon.entries.getOrNull(horizon.ordinal + 1)
    if (wider != null) {
        val used = plan.outcomes.values.mapNotNull { it.from }
        // The plan of the month or the year in which the period ends.
        val above = store.plan(horizon.end(start), wider).outcomes.filter { it.value.achieved != true && it.key !in used && it.value.text !in texts }
        for ((id, outcome) in above) {
            QuietButton((if (wider == Horizon.MONTH) t("Del mes: ", "From the month: ") else t("Del año: ", "From the year: ")) + outcome.text) {
                add(Outcome(outcome.text, from = id))
            }
        }
    }
    if (horizon != Horizon.WEEK) {
        for (goal in review.goals) {
            val text = goal.current?.value?.text ?: continue
            if (text in texts) continue
            QuietButton(t("Meta: ", "Milestone: ") + text) { add(Outcome(text, from = goal.id)) }
        }
    }
}

private fun round(value: Double) = kotlin.math.round(value * 2) / 2

/** Buttons to change the state of something without leaving the review. */
@Composable
internal fun Decisions(ui: Ui, entity: Entity, vararg to: Status) = Choices(
    to.map { status ->
        status to when (status) {
            Status.ACTIVE -> t("Ya puedo seguir", "I can go on")
            Status.WAITING -> t("A la espera", "Waiting")
            Status.PAUSED -> t("Pausar", "Pause")
            Status.CLOSED -> if ((entity as? Action)?.isRoutine == true) t("Retirar", "Retire") else t("Cerrar", "Close")
        }
    },
    { false },
) { status -> ui.offerUndo(nameOf(status), ui.store.setStatus(entity, status)) }

@Composable
private fun AllClear() = Hint(t("No queda nada por decidir aquí.", "There is nothing left to decide here."))
