// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Milestone
import gtd.core.MilestoneResult
import gtd.core.Members
import gtd.core.Project
import gtd.core.Question
import gtd.core.Status
import gtd.core.at
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private enum class Ask { NAME, PLACE, DATE, WHY_LEAVE }

/** What is being worked towards, how it goes and what helps. */
@Composable
fun GoalScreen(ui: Ui, id: String) {
    val store = ui.store
    val data = store.data
    val goal = data.goals[id]
    LaunchedEffect(goal == null) { if (goal == null) ui.nav.back() }
    if (goal == null) return
    var asking by remember { mutableStateOf<Ask?>(null) }
    val status = goal.status.at(store.today) ?: Status.ACTIVE
    fun change(edit: Goal.() -> Goal): Undo = store.data.goals[id]?.let { store.save(it.edit()) } ?: {}

    Page(ui, t("Objetivo", "Goal"), actions = {
        MoreMenu {
            Item(t("Cambiar el nombre", "Rename")) { asking = Ask.NAME }
            Item(t("Mover", "Move")) { asking = Ask.PLACE }
            if (status != Status.ACTIVE) Item(t("Activar", "Activate")) { store.setStatus(goal, Status.ACTIVE) }
            if (status != Status.PAUSED) Item(t("Pausar", "Pause")) { store.setStatus(goal, Status.PAUSED) }
            if (status != Status.CLOSED) {
                Item(t("Conseguido", "Achieved")) {
                    ui.offerUndo(t("Conseguido", "Achieved"), store.save(goal.copy(status = goal.status + (store.today to Status.CLOSED), closing = "")))
                }
                Item(t("Dejarlo", "Give it up")) { asking = Ask.WHY_LEAVE }
            }
            Item(t("Copiar enlace", "Copy link")) { ui.copyLink(goal) }
            Item(t("Borrar", "Delete")) { ui.offerUndo(t("${goal.name}, borrado", "${goal.name}, deleted"), store.delete(goal)) }
        }
    }) {
        Text(goal.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        if (status != Status.ACTIVE) {
            Hint(listOf(nameOf(status), goal.closing).filter { it.isNotBlank() }.joinToString(": "))
        }

        val current = goal.current
        if (current == null) {
            Hint(
                if (goal.past.isEmpty()) t("Está por concretar. Puede seguir así el tiempo que quieras.", "It is not concrete yet. It can stay like that as long as you want.")
                else t("No hay una meta en marcha.", "There is no milestone under way."),
            )
            MainButton(if (goal.answers.isEmpty()) t("Concretar", "Make it concrete") else t("Seguir concretando", "Go on making it concrete")) {
                ui.nav.open(Route.Concretize(id))
            }
        } else {
            CurrentMilestone(ui, goal, current.key, current.value, onDate = { asking = Ask.DATE })
        }

        SavedText(goal.note, t("Cómo va", "How it is going"), { text -> change { copy(note = text, noteDate = store.today) } })
        goal.noteDate?.let { Hint(t("Anotado: ", "Noted: ") + relativeDate(it, store.today)) }

        WhatHelps(ui, goal)

        if (goal.past.isNotEmpty()) {
            GroupHeader(t("Metas anteriores", "Earlier milestones"), "${goal.past.size}")
            for (m in goal.past) Hint("${m.text}\n${nameOf(m.result!!)}, ${relativeDate(m.resultDay ?: m.created, store.today)}")
        }
    }

    val close = { asking = null }
    when (asking) {
        Ask.NAME -> AskDialog(t("Nombre", "Name"), goal.name, onClose = close) { change { copy(name = it) } }
        Ask.PLACE -> PlaceDialog(ui, withProjects = false, onClose = close) { change { copy(place = it) } }
        Ask.DATE -> DateDialog(goal.current?.value?.checkOn, onClose = close, onClear = null) { day ->
            goal.current?.let { (key, m) -> change { copy(milestones = milestones + (key to m.copy(checkOn = day))) } }
        }
        Ask.WHY_LEAVE -> AskDialog(t("¿Por qué lo dejas?", "Why do you give it up?"), canBeEmpty = true, onClose = close) { why ->
            ui.offerUndo(t("Objetivo cerrado", "Goal closed"), change { copy(status = this.status + (store.today to Status.CLOSED), closing = why) })
        }
        null -> Unit
    }
}

@Composable
internal fun CurrentMilestone(ui: Ui, goal: Goal, key: String, m: Milestone, onDate: () -> Unit) {
    val store = ui.store
    fun finish(result: MilestoneResult) = store.save(
        goal.copy(milestones = goal.milestones + (key to m.copy(result = result, resultDay = store.today))),
    )
    GroupHeader(t("Meta", "Milestone"), null)
    Text(m.text, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
    if (m.measure.isNotBlank()) Hint(t("Estará cuando: ", "It will be done when: ") + m.measure)
    if (m.why.isNotBlank()) Hint(t("Porque ", "Because ") + m.why.replaceFirstChar { it.lowercase() })
    m.minutesPerWeek?.let { Hint(t("${duration(it)} a la semana", "${duration(it)} a week")) }
    val isTime = m.checkOn != null && m.checkOn!! <= store.today
    ValueRow(
        if (isTime) t("Toca comprobarla", "Time to check it") else t("Se comprueba", "To be checked"),
        m.checkOn?.let { relativeDate(it, store.today) } ?: t("Sin fecha", "No date"), onDate,
    )
    Choices(
        listOf(
            MilestoneResult.MET to t("Cumplida", "Met"), MilestoneResult.CHANGED to t("Cambiarla", "Change it"),
            MilestoneResult.DROPPED to t("Dejarla", "Drop it"),
        ),
        { false },
    ) { result ->
        val undo = finish(result)
        if (result == MilestoneResult.CHANGED) {
            // What was already answered is a good start for the new one.
            store.data.goals[goal.id]?.let { store.save(it.copy(answers = answersOf(m))) }
            ui.nav.open(Route.Concretize(goal.id))
        } else {
            ui.offerUndo("${m.text}: ${nameOf(result).lowercase()}", undo)
        }
    }
}

private fun answersOf(m: Milestone) = listOf(
    Question.SPECIFIC to m.text, Question.MEASURABLE to m.measure, Question.ACHIEVABLE to m.minutesPerWeek?.toString().orEmpty(),
    Question.RELEVANT to m.why,
).filter { it.second.isNotBlank() }.associate { it.first.name to it.second }

@Composable
private fun WhatHelps(ui: Ui, goal: Goal) {
    val store = ui.store
    val data = store.data
    val projects = data.projects.values.filter { goal.id in it.goals }.sortedBy { it.order }
    val actions = data.actions.values.filter { goal.id in it.goals && (it.isRoutine || Agenda.isOpen(it, data.records)) }.sortedBy { it.order }
    GroupHeader(t("Lo que ayuda", "What helps"), "${projects.size + actions.size}")
    for (project in projects) OptionRow(project.name) { ui.nav.open(Route.ShowPlace(project.id)) }
    for (action in actions) OptionRow(action.name) { ui.nav.open(Route.EditAction(action.id)) }
    AddField(t("Añadir una acción", "Add an action")) { store.save(store.newAction(it, goal.place).copy(goals = mapOf(goal.id to true))) }
}

/** Chooses which goals something helps. */
@Composable
fun GoalsDialog(ui: Ui, chosen: Members, onClose: () -> Unit, onChange: (Members) -> Unit) = ListDialog(
    t("Ayuda a", "It helps"), onClose, closeText = t("Listo", "Done"),
) {
    val goals = ui.store.data.goals.values.filter { (it.status.at(ui.store.today) ?: Status.ACTIVE) != Status.CLOSED || it.id in chosen }
    for (goal in goals.sortedBy { it.order }) {
        val isOn = goal.id in chosen
        SwitchRow(goal.name, null, isOn) { onChange(if (isOn) chosen - goal.id else chosen + (goal.id to true)) }
    }
}

fun namesOf(goals: Members, store: AppStore) =
    goals.keys.mapNotNull { store.data.goals[it]?.name }.sorted().joinToString().ifEmpty { t("Ninguno", "None") }

private enum class FirstAs { ACTION, HABIT, PROJECT }

/** The S.M.A.R.T. questions, one on each screen. It can be left halfway. */
@Composable
fun ConcretizeScreen(ui: Ui, id: String) {
    val store = ui.store
    val goal = store.data.goals[id]
    LaunchedEffect(goal == null) { if (goal == null) ui.nav.back() }
    if (goal == null) return
    var at by rememberSaveable { mutableIntStateOf(Question.entries.indexOfFirst { it.name !in goal.answers }.coerceAtLeast(0)) }
    val question = Question.entries[at]
    var answer by rememberSaveable(question) { mutableStateOf(goal.answers[question.name].orEmpty()) }
    var firstAs by rememberSaveable { mutableStateOf(FirstAs.ACTION) }
    var isPickingDate by remember { mutableStateOf(false) }

    fun keep(): Goal {
        val answers = if (answer.isBlank()) goal.answers - question.name else goal.answers + (question.name to answer.trim())
        return goal.copy(answers = answers).also { if (it != goal) store.save(it) }
    }

    // Leaving halfway, in whatever way, keeps what was written.
    var isFinished by remember { mutableStateOf(false) }
    val leave by rememberUpdatedState { if (!isFinished) keep() }
    DisposableEffect(Unit) { onDispose { leave() } }

    fun finish() {
        val answers = keep().answers
        isFinished = true
        fun of(q: Question) = answers[q.name].orEmpty()
        val milestone = Milestone(
            of(Question.SPECIFIC).ifBlank { goal.name }, store.today, of(Question.MEASURABLE), readNumber(of(Question.ACHIEVABLE))?.toInt(),
            of(Question.RELEVANT), runCatching { LocalDate.parse(of(Question.TIME)) }.getOrNull(),
        )
        val made = ArrayList<Entity>()
        made += goal.copy(answers = emptyMap(), milestones = goal.milestones + (Database.newId() to milestone))
        val link = mapOf(goal.id to true)
        val first = of(Question.FIRST_ACTION).takeIf { it.isNotBlank() }?.let { store.newAction(it, goal.place) }
        if (first != null && firstAs == FirstAs.PROJECT) {
            val project = Project(Database.newId(), milestone.text, store.today, goal.place, goals = link)
            made += project
            made += first.copy(place = project.id)
        } else if (first != null) {
            made += first.copy(goals = link)
        }
        val undo = store.save(*made.toTypedArray())
        ui.nav.back()
        ui.offerUndo(t("Meta creada", "Milestone created"), undo)
        if (first != null && firstAs == FirstAs.HABIT) ui.nav.open(Route.EditRoutine(first.id))
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(ui, goal.name)
        LinearProgressIndicator({ (at + 1f) / Question.entries.size }, Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                textOf(question),
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            if (question == Question.TIME) {
                val day = runCatching { LocalDate.parse(answer) }.getOrNull()
                Choices(
                    listOf(1, 3, 6, 12).map { n ->
                        store.today.plus(n, DateTimeUnit.MONTH).toString() to if (n == 1) t("En un mes", "In a month") else t("En $n meses", "In $n months")
                    },
                    { it == answer },
                ) { answer = it }
                ValueRow(t("Fecha", "Date"), day?.let { relativeDate(it, store.today) } ?: t("Elegir", "Choose")) { isPickingDate = true }
            } else {
                val isNumber = question == Question.ACHIEVABLE
                OutlinedTextField(
                    answer, { answer = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    singleLine = isNumber,
                    suffix = if (isNumber) ({ Text(t("min a la semana", "min a week")) }) else null,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, keyboardType = if (isNumber) KeyboardType.Number else KeyboardType.Text),
                )
            }
            Help(ui, goal, question)
            if (question == Question.FIRST_ACTION && answer.isNotBlank()) {
                GroupHeader(t("Se creará como", "It will be created as"), null)
                Choices(
                    listOf(
                        FirstAs.ACTION to t("Una acción", "One action"), FirstAs.HABIT to t("Algo que se repite", "Something that repeats"),
                        FirstAs.PROJECT to t("El principio de un proyecto", "The start of a project"),
                    ),
                    { it == firstAs },
                ) { firstAs = it }
            }
        }
        if (at < Question.entries.lastIndex) {
            MainButton(if (answer.isBlank()) t("Saltar", "Skip") else t("Siguiente", "Next")) {
                keep()
                at++
            }
        } else {
            MainButton(t("Crear la meta", "Create the milestone"), onClick = ::finish)
        }
        if (at > 0) QuietButton(t("Pregunta anterior", "Previous question")) {
            keep()
            at--
        }
    }
    if (isPickingDate) DateDialog(runCatching { LocalDate.parse(answer) }.getOrNull(), onClose = { isPickingDate = false }, onClear = null) { answer = "$it" }
}

private fun textOf(question: Question) = when (question) {
    Question.SPECIFIC -> t("¿Qué podrías hacer o enseñar si ya lo hubieras logrado?", "What could you do or show if you had already achieved it?")
    Question.MEASURABLE -> t("¿Cómo sabrás que está?", "How will you know that it is done?")
    Question.ACHIEVABLE -> t("¿Cuánto tiempo a la semana le das?", "How much time a week will you give it?")
    Question.RELEVANT -> t("¿Por qué esto y por qué ahora?", "Why this, and why now?")
    Question.TIME -> t("¿Cuándo compruebas si se ha cumplido?", "When will you check whether it is met?")
    Question.FIRST_ACTION -> t("¿Cuál es la primera acción?", "What is the first action?")
}

/** What the app knows that helps to answer. */
@Composable
private fun Help(ui: Ui, goal: Goal, question: Question) {
    val store = ui.store
    when (question) {
        Question.SPECIFIC -> Hint(t("Una cosa concreta, no todo el objetivo. Cuando se cumpla, elegirás la siguiente.", "One concrete thing, not the whole goal. When it is met, you will choose the next one."))
        Question.MEASURABLE -> goal.past.lastOrNull()?.takeIf { it.measure.isNotBlank() }?.let { Hint(t("En la meta anterior: ", "In the last milestone: ") + it.measure) }
        Question.ACHIEVABLE -> {
            val loads = remember(store.data, store.today) { (0..6).map { store.review.load(store.today.plus(it, DateTimeUnit.DAY)) } }
            Hint(t("Lo que ya tienes suma ", "What you already have adds up to ") + duration(loads.sumOf { it.minutes }) + t(" en los próximos siete días.", " in the next seven days."))
            if (loads.all { it.limit != null }) {
                val left = loads.sumOf { (it.limit!! - it.minutes).coerceAtLeast(0) }
                Hint(t("Según tus límites, quedan libres ", "According to your limits, there is ") + duration(left) + t(".", " free."))
            }
            Hint(t("Si no cabe, piensa de qué lo quitas.", "If it does not fit, think about what you take it from."))
        }
        Question.RELEVANT -> (store.data.areas[goal.place])?.direction?.takeIf { it.isNotBlank() }
            ?.let { Hint("${(store.data.areas[goal.place] as Area).name}: $it") }
        Question.TIME -> store.data.goals.values.filter { it.id != goal.id }.mapNotNull { other -> other.current?.value?.checkOn?.let { other.name to it } }
            .forEach { (name, day) -> Hint("$name: ${relativeDate(day, store.today)}") }
        Question.FIRST_ACTION -> {
            val active = store.review.goals.count { it.current != null && it.id != goal.id }
            if (active >= 3) {
                Hint(
                    t(
                        "Ya tienes $active objetivos con una meta en marcha. Con más de tres suele costar avanzar en todos.",
                        "You already have $active goals with a milestone under way. With more than three it is often hard to move all of them forward.",
                    ),
                )
            }
        }
    }
}

fun nameOf(result: MilestoneResult) = when (result) {
    MilestoneResult.MET -> t("Cumplida", "Met")
    MilestoneResult.CHANGED -> t("Cambiada", "Changed")
    MilestoneResult.DROPPED -> t("Dejada", "Dropped")
}
