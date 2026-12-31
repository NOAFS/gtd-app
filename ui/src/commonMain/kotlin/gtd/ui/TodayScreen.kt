// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Avoided
import gtd.core.Done
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Period
import gtd.core.Today
import gtd.core.candidates
import gtd.core.offeredTask
import gtd.core.routineFor
import gtd.core.startOf
import gtd.core.taskToGoOnWith
import kotlinx.datetime.LocalDate

internal enum class Group { TASK, ESSENTIAL, IMPORTANT, IMPROVEMENT, WIDE }

internal fun AppStore.titleOf(group: Group) = when (group) {
    Group.TASK -> t("Tarea del día", "Task of the day")
    Group.ESSENTIAL -> nameOf(Importance.ESSENTIAL)
    Group.IMPORTANT -> nameOf(Importance.IMPORTANT)
    Group.IMPROVEMENT -> nameOf(Importance.IMPROVEMENT)
    Group.WIDE -> t("Con más margen", "With more time")
}

internal fun groupOf(p: Pending, day: LocalDate) = groupOf(p.action, day, p.isTaskOfTheDay, p.isPressing)

private fun groupOf(d: Done, day: LocalDate) = groupOf(d.action, day, d.isTaskOfTheDay, d.wasPressing)

/** What had margin goes with the rest once it has none, so that it is not left behind in a closed group. */
private fun groupOf(action: Action, day: LocalDate, isTaskOfTheDay: Boolean, isPressing: Boolean) = when {
    isTaskOfTheDay -> Group.TASK
    !isPressing && action.routineFor(day)?.isWide == true -> Group.WIDE
    action.importance == Importance.ESSENTIAL -> Group.ESSENTIAL
    action.importance == Importance.IMPORTANT -> Group.IMPORTANT
    else -> Group.IMPROVEMENT
}

private const val AVOID = "AVOID"
private const val DONE = "DONE"
private const val PAUSED = "PAUSED"

internal fun hasAdvancedText() = t("Has avanzado. Sigue abierta.", "It advanced. It is still open.")

@Composable
fun TodayScreen(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val today = remember(store.data, day) { store.data.agenda.today(day) }
    val pending = today.pending.groupBy { groupOf(it, day) }
    val done = today.done.groupBy { groupOf(it, day) }
    val open = store.openGroups
    var isChoosingTask by remember { mutableStateOf(false) }
    var isAskingRoutine by remember { mutableStateOf<Action?>(null) }
    var options by remember { mutableStateOf<Pending?>(null) }
    var pausedOptions by remember { mutableStateOf<Pending?>(null) }
    // Whoever opens what is paused is looking for something, so its groups begin open.
    var closedPaused by rememberSaveable { mutableStateOf(emptyList<String>()) }

    val isPast = day != store.today
    DisposableEffect(isPast) {
        if (isPast) ui.nav.backToPresent = { store.show(store.today) }
        onDispose { ui.nav.backToPresent = null }
    }

    fun advance(action: Action) = ui.offerUndo(t("Hecho por hoy. La tarea sigue abierta.", "Done for today. The task is still open."), store.advance(action))

    fun LazyListScope.rows(group: Group, goesOn: Boolean = false) {
        val left = pending[group].orEmpty()
        items(left.size, key = { "${group.name}-${left[it].action.id}" }) { i ->
            val p = left[i]
            InBlock(i == 0, i == left.lastIndex && !goesOn) {
                ActionRow(titleOf(p.action, p.variant), noteOf(p, day), false, { ui.touch(p) }, { options = p }, atRight = store.atRight(p, day), opening = ui.opening(p.action.id))
            }
        }
    }

    // In a wide window, what is not for now is behind a button for each thing, all in one line.
    val hasButtons = isWide
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "date") { DateHeader(ui) }

        val task = pending[Group.TASK]?.firstOrNull()?.action
        if (task != null) {
            item(key = "task") { GroupHeader(store.titleOf(Group.TASK), null) }
            rows(Group.TASK, goesOn = !task.isRoutine)
            if (!task.isRoutine) item(key = "advance") {
                InBlock(isFirst = false, isLast = true) {
                    QuietButton(t("He avanzado", "I made progress")) { if (store.data.settings.taskRoutine == null && today.pending.any { it.action.isRoutine }) isAskingRoutine = task else advance(task) }
                }
            }
        } else if (day == store.today && store.data.settings.taskOfTheDay && (store.data.agenda.next(day).isNotEmpty() || pausedToChoose(store, today).isNotEmpty()) && done[Group.TASK] == null && today.advanced.isEmpty()) {
            taskToChoose(store) { isChoosingTask = true }
        }

        if (pending.isEmpty()) {
            val isNew = store.data.actions.isEmpty()
            item(key = "nothing") {
                Empty(
                    if (isNew) t("Todavía no hay nada", "There is nothing yet") else t("Nada más por hoy", "Nothing else today"),
                    if (isNew) t("Toca + y escribe lo primero que tengas en la cabeza.", "Touch + and write the first thing on your mind.") else null,
                )
            }
        }

        for (group in listOf(Group.ESSENTIAL, Group.IMPORTANT, Group.IMPROVEMENT, Group.WIDE)) {
            // They stay in their place whatever is opened with them, which is seen below.
            if (hasButtons && group == Group.IMPROVEMENT) item(key = "buttons") {
                GroupButtons(
                    store,
                    ASIDE.map { Triple(it.name, store.titleOf(it), pending[it].orEmpty().size) } + listOf(
                        Triple(PAUSED, pausedText(), today.paused.size), Triple(AVOID, avoidText(), today.avoid.size), Triple(DONE, doneText(), today.countDone()),
                    ),
                )
            }
            val left = pending[group].orEmpty()
            val finished = done[group].orEmpty().count { d -> left.none { it.action.id == d.action.id } }
            if (left.isEmpty()) continue
            val closable = group != Group.ESSENTIAL
            val isOpen = !closable || group.name in open
            if (hasButtons && !isOpen && group in ASIDE) continue
            item(key = group.name) {
                GroupHeader(
                    store.titleOf(group), t("$finished de ${left.size + finished}", "$finished of ${left.size + finished}"), isOpen,
                    onClick = if (closable) ({ store.toggleGroup(group.name) }) else null,
                )
            }
            if (isOpen) rows(group)
        }

        paused(ui, hasButtons, today.paused, closedPaused, { closedPaused = if (it in closedPaused) closedPaused - it else closedPaused + it }) { pausedOptions = it }
        avoided(ui, hasButtons, today.avoid)
        finished(ui, hasButtons, today)
    }

    isAskingRoutine?.let { action ->
        RoutineOfTheTaskDialog(ui, today.pending.map { it.action }.filter { it.isRoutine }, { isAskingRoutine = null }) {
            store.save(store.data.settings.copy(taskRoutine = it?.id.orEmpty()))
            advance(action)
        }
    }
    options?.let { p -> OptionsSheet(ui, p, onClose = { options = null }) }
    pausedOptions?.let { p -> OptionsSheet(ui, p, isPaused = true, onClose = { pausedOptions = null }) }
    if (isChoosingTask) {
        val possible = today.pending.map { it.action }.filter { !it.isRoutine } + store.data.agenda.next(day)
        val first = store.data.candidates(store.plan(startOf(Period.WEEK, day))).mapTo(HashSet()) { it.id }
        TaskOfTheDayDialog(ui, possible.sortedBy { it.id !in first }, pausedToChoose(store, today)) { isChoosingTask = false }
    }
}

/** What has a button in a wide window while it is closed, besides what is paused, to avoid and done. */
private val ASIDE = listOf(Group.IMPROVEMENT, Group.WIDE)

private fun avoidText() = t("Evitar", "Avoid")

private fun doneText() = t("Hechas", "Done")

private fun Today.countDone() = advanced.size + done.count { d -> pending.none { it.action.id == d.action.id } }

/** Opens and closes the groups that have something, each with its name, its title and how much it has. */
@Composable
private fun GroupButtons(store: AppStore, groups: List<Triple<String, String, Int>>) =
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, title, count) in groups) if (count > 0) FilterChip(name in store.openGroups, { store.toggleGroup(name) }, { Text("$title $count") }, shape = CircleShape)
    }

private fun placeOf(store: AppStore, action: Action) = store.data.place(action.place)?.let(::nameOfPlace)

private fun AppStore.atRight(p: Pending, day: LocalDate): AtRight {
    val (time, minutes) = p.action.time?.let(::shortTime) to p.action.minutes?.let(::duration)
    return AtRight(
        listOfNotNull(noteOf(p, day, withDuration = false, withTime = false), minutes.takeIf { time != null }, placeOf(this, p.action)).joinToString(" · ").ifEmpty { null },
        time ?: minutes,
    )
}

/** What a rest pauses can be chosen as the task of the day, but it is not offered. */
private fun pausedToChoose(store: AppStore, today: Today): List<Action> =
    today.paused.map { it.action }.filter { !it.isRoutine } + store.data.agenda.nextPaused(today.day)

/** What can be the task of the day, when there is none yet. */
private fun LazyListScope.taskToChoose(store: AppStore, onChoose: () -> Unit) {
    val day = store.shownDay
    val offered = store.data.offeredTask(day)
    val last = offered?.takeIf { it.id == store.data.taskToGoOnWith(day)?.id }
    val next = offered.takeIf { last == null }
    if (last != null) item(key = "go-on") {
        QuietButton(t("Seguir con «${last.name}»", "Go on with “${last.name}”")) { store.chooseTaskOfTheDay(last) }
    }
    if (next != null) item(key = "by-order") {
        QuietButton(t("Tarea del día: ¿«${next.name}»?", "Task of the day: “${next.name}”?")) { store.chooseTaskOfTheDay(next) }
    }
    item(key = "choose") {
        QuietButton(if (next == null) t("Elegir la tarea del día", "Choose the task of the day") else t("Elegir otra", "Choose another"), onChoose)
    }
}

internal fun pausedText() = t("En pausa", "Paused")

internal fun pausedHelp() = t("Si haces algo, márcalo y cuenta. Lo demás no cuenta como fallo.", "If you do something, mark it and it counts. The rest does not count as missed.")

/** What a rest has left out, for whoever does something of it all the same. Each thing is in the same group as without the rest. */
private fun LazyListScope.paused(ui: Ui, isClosedAside: Boolean, paused: List<Pending>, closed: List<String>, onToggle: (String) -> Unit, onHold: (Pending) -> Unit) {
    if (paused.isEmpty()) return
    val store = ui.store
    val isOpen = PAUSED in store.openGroups
    if (isClosedAside && !isOpen) return
    item(key = PAUSED) { GroupHeader(pausedText(), "${paused.size}", isOpen) { store.toggleGroup(PAUSED) } }
    if (!isOpen) return
    item(key = "paused-help") { Hint(pausedHelp()) }
    for ((group, left) in paused.groupBy { groupOf(it, store.shownDay) }.entries.sortedBy { it.key }) {
        val isGroupOpen = group.name !in closed
        item(key = "$PAUSED-${group.name}") {
            GroupHeader(store.titleOf(group), "${left.size}", isGroupOpen, isInside = true) { onToggle(group.name) }
        }
        if (isGroupOpen) items(left.size, key = { "$PAUSED-${group.name}-${left[it].action.id}" }) { i ->
            val p = left[i]
            InBlock(i == 0, i == left.lastIndex) {
                ActionRow(
                    titleOf(p.action, p.variant), noteOf(p, store.shownDay), false, { ui.touch(p) }, { onHold(p) },
                    atRight = store.atRight(p, store.shownDay), opening = ui.opening(p.action.id),
                )
            }
        }
    }
}

private fun LazyListScope.avoided(ui: Ui, isClosedAside: Boolean, avoided: List<Avoided>) {
    if (avoided.isEmpty()) return
    val store = ui.store
    val isOpen = AVOID in store.openGroups
    if (isClosedAside && !isOpen) return
    item(key = AVOID) { GroupHeader(avoidText(), "${avoided.size}", isOpen) { store.toggleGroup(AVOID) } }
    if (isOpen) {
        items(avoided.size, key = { "avoid-${avoided[it].action.id}" }) { i ->
            val a = avoided[i]
            InBlock(i == 0, i == avoided.lastIndex) {
                AvoidRow(a.action.name, a.records.size, { store.takeBack(a) }, { ui.nav.open(Route.EditAction(a.action.id)) }) {
                    ui.offerUndo(t("${a.action.name}, anotado", "${a.action.name}, noted"), store.happened(a))
                }
            }
        }
    }
}

private fun LazyListScope.finished(ui: Ui, isClosedAside: Boolean, today: Today) {
    val store = ui.store
    val day = store.shownDay
    val isOpen = DONE in store.openGroups
    val finished = today.done.filter { d -> today.pending.none { it.action.id == d.action.id } }
    val count = today.countDone()
    if (count > 0 && (isOpen || !isClosedAside)) {
        item(key = DONE) { GroupHeader(doneText(), "$count", isOpen) { store.toggleGroup(DONE) } }
        if (isOpen) {
            items(today.advanced.size, key = { "advanced-${today.advanced[it].id}" }) { i ->
                val a = today.advanced[i]
                InBlock(i == 0, i == count - 1) {
                    ActionRow(a.name, hasAdvancedText(), true, { store.takeBackAdvance(a) }, { ui.nav.open(Route.EditAction(a.id)) }, opening = ui.opening(a.id))
                }
            }
            items(finished.size, key = { "done-${finished[it].action.id}" }) { i ->
                val d = finished[i]
                InBlock(i == 0 && today.advanced.isEmpty(), i == finished.lastIndex) {
                    val asks = d.action.measuresAsked.isNotEmpty()
                    val note = d.note.split(' ', '\n').filter { it.isNotBlank() }.joinToString(" ").ifEmpty { null }
                    ActionRow(
                        titleOf(d.action, d.variant),
                        listOfNotNull(
                            store.markedAt(d, day)?.let(::shortTime),
                            notedValues(d.action, d.measures) ?: t("Sin anotar nada. Toca para hacerlo.", "Nothing noted. Touch to do it.").takeIf { asks && note == null },
                        ).joinToString(" · ").ifEmpty { null },
                        true,
                        { if (asks) ui.changeNoted(d) else store.undo(d) },
                        { ui.nav.open(Route.EditAction(d.action.id)) },
                        clickLabel = if (asks) t("Cambiar lo anotado", "Change what was noted") else t("Deshacer", "Undo"),
                        beginning = note,
                        atRight = AtRight(notedValues(d.action, d.measures) ?: placeOf(store, d.action), store.markedAt(d, day)?.let(::shortTime)).takeUnless { asks && note == null && notedValues(d.action, d.measures) == null },
                        opening = ui.opening(d.action.id),
                    )
                }
            }
        }
    }
}

/** Which routine is done by working on the task of the day. [onChoose] gets null for none. */
@Composable
internal fun RoutineOfTheTaskDialog(ui: Ui, routines: List<Action>, onClose: () -> Unit, onChoose: (Action?) -> Unit) =
    ListDialog(t("¿Qué rutina cumples con esto?", "Which routine does this fulfil?"), onClose) {
        fun choose(action: Action?) {
            onClose()
            onChoose(action)
        }
        Hint(
            t(
                "Se marcará al avanzar en la tarea del día o al terminarla. Se cambia en Ajustes, en Funciones.",
                "It will be marked when the task of the day advances or is finished. You can change it in Settings, in Features.",
            ),
        )
        OptionRow(t("Ninguna", "None")) { choose(null) }
        for (action in routines.sortedBy { !it.name.contains(t("tarea", "task"), ignoreCase = true) }) OptionRow(action.name) { choose(action) }
    }

/** Choosing with a touch. In the list of Next, a touch would complete the action instead. */
@Composable
private fun TaskOfTheDayDialog(ui: Ui, actions: List<Action>, paused: List<Action>, onClose: () -> Unit) = ListDialog(t("Tarea del día", "Task of the day"), onClose) {
    @Composable
    fun rows(of: List<Action>) {
        for (action in of) OptionRow(action.name) {
            ui.store.chooseTaskOfTheDay(action)
            onClose()
        }
    }
    val shown = actions.take(MANY_TASKS)
    val shownPaused = paused.take(MANY_TASKS - shown.size)
    rows(shown)
    if (shownPaused.isNotEmpty()) GroupHeader(pausedText(), null)
    rows(shownPaused)
    if (actions.size + paused.size > MANY_TASKS) Hint(t("Para elegir otra, mantenla pulsada en Siguientes.", "To choose another one, hold it in Next."))
}

internal const val MANY_TASKS = 40

fun titleOf(action: Action, variant: String?) = if (variant == null) action.name else "${action.name} · $variant"

internal fun noteOf(p: Pending, day: LocalDate, withDuration: Boolean = true, withTime: Boolean = true): String? {
    val times = p.occasion?.times ?: 1
    val steps = p.action.steps.values
    return listOfNotNull(
        p.action.time?.takeIf { withTime }?.let(::shortTime),
        (p.occasion?.start ?: p.action.due)?.takeIf { p.late }?.let { since(it, day) },
        t("último día", "last day").takeIf { p.lastChance },
        t("${p.doneTimes} de $times veces", "${p.doneTimes} of $times times").takeIf { times > 1 },
        usualText(p.action),
        t("${steps.count { it.done }} de ${steps.size} pasos", "${steps.count { it.done }} of ${steps.size} steps")
            .takeIf { steps.isNotEmpty() },
        p.action.minutes?.takeIf { withDuration }?.let(::duration),
    ).joinToString(" · ").ifEmpty { null }
}
