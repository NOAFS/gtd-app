// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Entity
import gtd.core.Gain
import gtd.core.Goal
import gtd.core.Project
import gtd.core.Status
import gtd.core.at
import gtd.core.log.Snapshot
import gtd.core.routineFor
import gtd.data.Database

private enum class PlaceQuestion { NAME, PLACE, NEW_PROJECT, NEW_AREA, NEW_GOAL, GOALS, GAIN }

/** Everything that has no place. Otherwise what is paused or not due yet could only be searched for. */
@Composable
fun LooseScreen(ui: Ui) = Page(ui, nameOfPlace(null)) {
    if (ui.store.data.movableFrom(null).size > 1) {
        QuietButton(t("Mover varias a la vez", "Move several at once")) { ui.nav.open(Route.MoveSeveral(null)) }
    }
    ActionsOf(ui, null)
}

/** What is still to be done in [place], or in none, in the order of its screen. */
internal fun Snapshot.movableFrom(place: String?) =
    actionsAt(place).filter { it.isRoutine || Agenda.isOpen(it, records) }.sortedBy { it.isRoutine }

internal fun Snapshot.countLoose() = movableFrom(null).size

/** An area or a project, with everything in it. */
@Composable
fun PlaceScreen(ui: Ui, id: String) {
    val store = ui.store
    val data = store.data
    val place = data.place(id)
    // It may have been deleted, here or on another phone.
    LaunchedEffect(place == null) { if (place == null) ui.nav.back() }
    if (place == null) return
    var asking by remember { mutableStateOf<PlaceQuestion?>(null) }
    val own = if (place is Project) place.status else (place as Area).status
    val status = own.at(store.today) ?: Status.ACTIVE

    fun change(to: Status) = ui.offerUndo("${nameOfPlace(place)}: ${nameOf(to).lowercase()}", store.setStatus(place, to))

    Page(ui, nameOfPlace(place), actions = {
        MoreMenu {
            Item(t("Cambiar el nombre", "Rename")) { asking = PlaceQuestion.NAME }
            Item(t("Mover", "Move")) { asking = PlaceQuestion.PLACE }
            Item(t("Subir en la lista", "Move up")) { ui.moveUp(place) }
            if (data.movableFrom(id).size > 1) {
                Item(t("Mover varias acciones", "Move several actions")) { ui.nav.open(Route.MoveSeveral(id)) }
            }
            if (status != Status.ACTIVE) Item(t("Activar", "Activate")) { change(Status.ACTIVE) }
            if (status != Status.PAUSED) Item(t("Pausar", "Pause")) { change(Status.PAUSED) }
            if (place is Project && status != Status.WAITING) Item(t("Poner a la espera", "Set as waiting")) { change(Status.WAITING) }
            if (status != Status.CLOSED) Item(t("Cerrar", "Close")) { change(Status.CLOSED) }
            Item(t("Copiar enlace", "Copy link")) { ui.copyLink(place) }
            Item(t("Borrar", "Delete")) {
                ui.offerUndo(t("${nameOfPlace(place)}, borrado", "${nameOfPlace(place)}, deleted"), store.deletePlace(place))
            }
        }
    }) {
        if (status != Status.ACTIVE) {
            Text(
                nameOf(status),
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        when (place) {
            is Project -> {
                SavedText(place.note, t("Cómo va", "Where it stands"), { text ->
                    data.projects[id]?.let { store.save(it.copy(note = text, noteDate = store.today)) }
                })
                place.noteDate?.let { Hint(t("Anotado: ", "Noted: ") + relativeDate(it, store.today)) }
                SwitchRow(
                    t("En orden", "In order"),
                    t("Solo la primera acción pendiente sale en Siguientes", "Only the first open action appears in Next"),
                    place.ordered,
                ) { store.save(place.copy(ordered = it)) }
                if (data.goals.isNotEmpty() && data.settings.goals) ValueRow(t("Ayuda a", "It helps"), namesOf(place.goals, store)) { asking = PlaceQuestion.GOALS }
            }
            is Area -> {
                SavedText(place.direction, t("Hacia dónde quieres que vaya", "Where you want it to go"), { text ->
                    data.areas[id]?.let { store.save(it.copy(direction = text)) }
                })
                if (data.settings.attributes || data.settings.coins) {
                    ValueRow(t("Las acciones nuevas suman", "New actions give"), describe(place.gain, store)) { asking = PlaceQuestion.GAIN }
                }
            }
        }
        ActionsOf(ui, id)
        if (place is Area) {
            val projects = data.projects.values.filter { it.place == id }.sortedBy { it.order }
            val goals = data.goals.values.filter { it.place == id }.sortedBy { it.order }
            if (data.settings.goals) {
                GroupHeader(t("Objetivos", "Goals"), "${goals.size}")
                for (g in goals) OptionRow(g.name) { ui.nav.open(Route.ShowGoal(g.id)) }
                QuietButton(t("Nuevo objetivo", "New goal")) { asking = PlaceQuestion.NEW_GOAL }
            }
            GroupHeader(t("Proyectos", "Projects"), "${projects.size}")
            for (p in projects) OptionRow(p.name) { ui.nav.open(Route.ShowPlace(p.id)) }
            QuietButton(t("Nuevo proyecto", "New project")) { asking = PlaceQuestion.NEW_PROJECT }
            val areas = data.areas.values.filter { it.parent == id }.sortedBy { it.order }
            if (areas.isNotEmpty()) GroupHeader(t("Áreas dentro", "Areas inside"), "${areas.size}")
            for (a in areas) OptionRow(a.name) { ui.nav.open(Route.ShowPlace(a.id)) }
            QuietButton(t("Nueva área dentro", "New area inside")) { asking = PlaceQuestion.NEW_AREA }
        }
    }

    val close = { asking = null }
    when (asking) {
        PlaceQuestion.NAME -> AskDialog(t("Nombre", "Name"), nameOfPlace(place), onClose = close) {
            store.save(if (place is Project) place.copy(name = it) else (place as Area).copy(name = it))
        }
        PlaceQuestion.PLACE -> PlaceDialog(ui, withProjects = false, without = id, onClose = close) {
            store.save(if (place is Project) place.copy(place = it) else (place as Area).copy(parent = it))
        }
        PlaceQuestion.NEW_PROJECT -> AskNewProject(ui, id, close)
        PlaceQuestion.NEW_AREA -> AskDialog(t("Nombre del área", "Name of the area"), onClose = close) {
            store.save(Area(Database.newId(), it, parent = id, order = (data.areas.values.maxOfOrNull { a -> a.order } ?: 0.0) + 1))
        }
        PlaceQuestion.NEW_GOAL -> AskNewGoal(ui, id, close)
        PlaceQuestion.GOALS -> GoalsDialog(ui, (place as Project).goals, close) { goals ->
            store.data.projects[id]?.let { store.save(it.copy(goals = goals)) }
        }
        PlaceQuestion.GAIN -> GainDialog(ui, (place as Area).gain ?: Gain(), close) { gain ->
            store.data.areas[id]?.let { store.save(it.copy(gain = gain)) }
        }
        null -> Unit
    }
}

@Composable
internal fun AskNewProject(ui: Ui, place: String?, onClose: () -> Unit) =
    AskDialog(t("Nombre del proyecto", "Name of the project"), help = t("Algo que se termina y necesita varias acciones.", "Something that finishes and needs several actions."), onClose = onClose) {
        val project = Project(Database.newId(), it, ui.store.today, place, order = ui.store.nextProjectOrder(place))
        ui.store.save(project)
        ui.nav.open(Route.ShowPlace(project.id))
    }

@Composable
internal fun AskNewGoal(ui: Ui, place: String?, onClose: () -> Unit) =
    AskDialog(t("¿Qué quieres lograr?", "What do you want to achieve?"), onClose = onClose) {
        val goal = Goal(Database.newId(), it, ui.store.today, place, order = (ui.store.data.goals.values.maxOfOrNull { g -> g.order } ?: 0.0) + 1)
        ui.store.save(goal)
        ui.nav.open(Route.ShowGoal(goal.id))
    }

private fun AppStore.nextProjectOrder(place: String?) =
    (data.projects.values.filter { it.place == place }.maxOfOrNull { it.order } ?: 0.0) + 1

/** Where something has to go to be just before the one above it. Only it changes, and not its neighbours. */
internal fun orderAbove(orders: List<Double>, at: Int): Double =
    if (at < 2) orders[0] - 1 else (orders[at - 2] + orders[at - 1]) / 2

internal fun Ui.moveUp(one: Entity) {
    val data = store.data
    fun <T : Entity> among(list: List<T>, order: (T) -> Double): Double? {
        val at = list.indexOfFirst { it.id == one.id }
        return if (at < 1) null else orderAbove(list.map(order), at)
    }
    when (one) {
        is Project -> among(data.projects.values.filter { it.place == one.place }.sortedBy { it.order }) { it.order }?.let { store.save(one.copy(order = it)) }
        is Area -> among(data.areas.values.filter { it.parent == one.parent }.sortedBy { it.order }) { it.order }?.let { store.save(one.copy(order = it)) }
        is Action -> among(
            data.actionsAt(data.place(one.place)?.id).filter { it.isRoutine == one.isRoutine && (it.isRoutine || Agenda.isOpen(it, data.records)) },
        ) { it.order }?.let { store.save(one.copy(order = it)) }
    }
}

/** What is in [place] or, if it is null, in none that still exists. */
private fun Snapshot.actionsAt(place: String?) = actions.values.filter { if (place == null) place(it.place) == null else it.place == place }.sortedWith(compareBy({ it.order }, { it.created }))

@Composable
private fun ActionsOf(ui: Ui, place: String?) {
    val store = ui.store
    val data = store.data
    var showDone by rememberSaveable { mutableStateOf(false) }
    val all = remember(data) { data.actionsAt(place) }
    val (routines, single) = all.partition { it.isRoutine }
    val (open, done) = single.partition { Agenda.isOpen(it, data.records) }

    GroupHeader(t("Acciones", "Actions"), "${open.size}")
    for (action in open) {
        ActionRow(action.name, noteInPlace(ui, action), false, { ui.touch(action) }, { ui.nav.open(Route.EditAction(action.id)) })
    }
    AddField(t("Añadir una acción", "Add an action")) { store.save(store.newAction(it, place)) }
    if (routines.isNotEmpty()) GroupHeader(t("Rutinas", "Routines"), "${routines.size}")
    for (action in routines) {
        Column {
            OptionRow(action.name) { ui.nav.open(Route.EditAction(action.id)) }
            Hint(noteInPlace(ui, action).orEmpty())
        }
    }
    if (done.isNotEmpty()) {
        GroupHeader(t("Hechas", "Done"), "${done.size}", showDone) { showDone = !showDone }
        if (showDone) for (action in done) ActionRow(action.name, null, true, { store.reopen(action) }, { ui.nav.open(Route.EditAction(action.id)) })
    }
}

internal fun noteInPlace(ui: Ui, action: Action): String? {
    val status = action.statusAt(ui.store.today)
    return listOfNotNull(
        nameOf(status).takeIf { status != Status.ACTIVE },
        action.waitingFor.takeIf { status == Status.WAITING && it.isNotBlank() },
        (action.routineFor(ui.store.today) ?: action.routine.values.firstOrNull())?.let(::describe),
        action.due?.let { relativeDate(it, ui.store.today) },
        action.minutes?.let(::duration),
    ).joinToString(" · ").ifEmpty { null }
}
