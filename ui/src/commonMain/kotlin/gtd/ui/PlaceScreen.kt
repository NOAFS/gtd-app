// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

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
import gtd.core.Inside
import gtd.core.Project
import gtd.core.Status
import gtd.core.actionsAt
import gtd.core.areasIn
import gtd.core.at
import gtd.core.goalsIn
import gtd.core.inside
import gtd.core.listWith
import gtd.core.movableFrom
import gtd.core.moved
import gtd.core.orderAfter
import gtd.core.projectsIn
import gtd.core.routineFor
import gtd.core.title
import gtd.data.Database

private enum class PlaceQuestion { NAME, PLACE, NEW_PROJECT, NEW_AREA, NEW_GOAL, GOALS, GAIN, APPLY_GAIN, DELETE, MOVE_AND_DELETE }

/** Everything that has no place. Otherwise what is paused or not due yet could only be searched for. */
@Composable
fun LooseScreen(ui: Ui) = Page(ui, nameOfPlace(null)) {
    if (ui.store.data.movableFrom(null).size > 1) {
        QuietButton(t("Mover varias a la vez", "Move several at once")) { ui.nav.open(Route.MoveSeveral(null)) }
    }
    if (ui.store.data.hasOrder(null)) QuietButton(t("Ordenar", "Put in order")) { ui.nav.open(Route.Arrange(null)) }
    ActionsOf(ui, null)
}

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
    // What was proposed here, by the area or by one above it, before changing it.
    var gainBefore by remember { mutableStateOf(Gain()) }
    val status = place.statusAt(store.today)

    fun offerUndoOfDeleting(undo: Undo) = ui.offerUndo(t("${place.name}, borrado", "${place.name}, deleted"), undo)
    fun change(to: Status) = ui.offerUndo("${place.name}: ${nameOf(to).lowercase()}", store.setStatus(place, to))

    Page(ui, place.name, actions = {
        MoreMenu {
            Item(t("Cambiar el nombre", "Rename")) { asking = PlaceQuestion.NAME }
            Item(t("Mover", "Move")) { asking = PlaceQuestion.PLACE }
            ItemsToMove(ui, place)
            if (data.hasOrder(id)) Item(t("Ordenar lo de dentro", "Put what is inside in order")) { ui.nav.open(Route.Arrange(id)) }
            if (data.movableFrom(id).size > 1) {
                Item(t("Mover varias acciones", "Move several actions")) { ui.nav.open(Route.MoveSeveral(id)) }
            }
            if (status != Status.ACTIVE) Item(t("Activar", "Activate")) { change(Status.ACTIVE) }
            if (status != Status.PAUSED) Item(t("Pausar", "Pause")) { change(Status.PAUSED) }
            if (place is Project && status != Status.WAITING) Item(t("Poner a la espera", "Set as waiting")) { change(Status.WAITING) }
            if (status != Status.CLOSED) Item(t("Cerrar", "Close")) { change(Status.CLOSED) }
            Item(t("Copiar enlace", "Copy link")) { ui.copyLink(place) }
            Item(t("Borrar", "Delete")) {
                if (if (place is Project) store.openIn(place).isNotEmpty() else data.inside(id).isNotEmpty()) asking = PlaceQuestion.DELETE
                else offerUndoOfDeleting(store.deletePlace(place))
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
                NewBlock()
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
                    ValueRow(t("Las acciones nuevas suman", "New actions give"), describe(place.gain, store)) {
                        gainBefore = store.gainsIn(id).at(store.today) ?: Gain()
                        asking = PlaceQuestion.GAIN
                    }
                }
            }
        }
        ActionsOf(ui, id)
        if (place is Area) {
            val projects = data.projectsIn(id)
            val goals = data.goalsIn(id)
            if (data.settings.goals) {
                GroupHeader(t("Objetivos", "Goals"), "${goals.size}")
                for (g in goals) OptionRow(g.name) { ui.nav.open(Route.ShowGoal(g.id)) }
                QuietButton(t("Nuevo objetivo", "New goal")) { asking = PlaceQuestion.NEW_GOAL }
            }
            GroupHeader(t("Proyectos", "Projects"), "${projects.size}")
            for (p in projects) OptionRow(p.name) { ui.nav.open(Route.ShowPlace(p.id)) }
            QuietButton(t("Nuevo proyecto", "New project")) { asking = PlaceQuestion.NEW_PROJECT }
            val areas = data.areasIn(id)
            GroupHeader(t("Áreas dentro", "Areas inside"), "${areas.size}")
            for (a in areas) OptionRow(a.name) { ui.nav.open(Route.ShowPlace(a.id)) }
            QuietButton(t("Nueva área dentro", "New area inside")) { asking = PlaceQuestion.NEW_AREA }
        }
    }

    val close = { asking = null }
    when (asking) {
        PlaceQuestion.NAME -> AskDialog(t("Nombre", "Name"), place.name, onClose = close) {
            store.save(if (place is Project) place.copy(name = it) else (place as Area).copy(name = it))
        }
        PlaceQuestion.PLACE -> PlaceDialog(ui, withProjects = false, without = id, onClose = close) {
            store.save(if (place is Project) place.copy(place = it) else (place as Area).copy(parent = it))
        }
        PlaceQuestion.NEW_PROJECT -> AskNewProject(ui, id, close)
        PlaceQuestion.NEW_AREA -> AskDialog(t("Nombre del área", "Name of the area"), onClose = close) {
            store.save(store.newArea(it, parent = id))
        }
        PlaceQuestion.NEW_GOAL -> AskNewGoal(ui, id, close)
        PlaceQuestion.GOALS -> GoalsDialog(ui, (place as Project).goals, close) { goals ->
            store.data.projects[id]?.let { store.save(it.copy(goals = goals)) }
        }
        PlaceQuestion.GAIN -> GainDialog(ui, (place as Area).gain ?: Gain(), onClose = {
            val changed = store.data.areas[id]?.gain?.takeIf { !it.isLike(gainBefore) }
            val isUseful = changed != null && store.askedByGain(id, gainBefore).first.any { !(it.gains.at(store.today) ?: Gain()).isLike(changed) }
            asking = if (isUseful) PlaceQuestion.APPLY_GAIN else null
        }) { gain ->
            store.data.areas[id]?.let { store.save(it.copy(gain = gain)) }
        }
        PlaceQuestion.APPLY_GAIN -> ApplyGainDialog(ui, place as Area, gainBefore, close)
        PlaceQuestion.DELETE ->
            if (place is Project) DeleteProjectDialog(ui, place, close, ::offerUndoOfDeleting)
            else DeleteAreaDialog(ui, place as Area, close, onMove = { asking = PlaceQuestion.MOVE_AND_DELETE }, ::offerUndoOfDeleting)
        PlaceQuestion.MOVE_AND_DELETE -> PlaceDialog(
            ui, withNone = false, withProjects = false, without = id, title = t("¿A qué área lo muevo?", "Which area should it go to?"), onClose = close,
        ) { to -> if (to != null) offerUndoOfDeleting(store.deleteMoving(place as Area, to)) }
        null -> Unit
    }
}

/** What to do with what is still open in a project that is going to be deleted. */
@Composable
private fun DeleteProjectDialog(ui: Ui, project: Project, onClose: () -> Unit, onDeleted: (Undo) -> Unit) {
    val store = ui.store
    val open = store.openIn(project).size
    val above = store.data.place(project.place)
    fun answer(delete: (Project) -> Undo) {
        onClose()
        onDeleted(delete(project))
    }
    ListDialog(t("¿Borrar «${project.name}»?", "Delete “${project.name}”?"), onClose) {
        Hint(
            if (open == 1) t("Queda 1 acción abierta. ¿Qué hago con ella?", "1 action is still open. What should happen to it?")
            else t("Quedan $open acciones abiertas. ¿Qué hago con ellas?", "$open actions are still open. What should happen to them?"),
        )
        OptionRow(
            if (above == null) t("Conservar las acciones, sin sitio", "Keep the actions, without a place")
            else t("Conservar las acciones, en ${above.name}", "Keep the actions, in ${above.name}"),
            t("Se borra solo el proyecto.", "Only the project is deleted."),
        ) { answer(store::deleteKeepingActions) }
        OptionRow(
            t("Borrar también las acciones", "Delete the actions too"),
            t("Todo va a la papelera, y allí queda 30 días.", "Everything goes to the trash, and stays there for 30 days."),
        ) { answer(store::deletePlace) }
    }
}

/** What to do with everything that is in an area that is going to be deleted. */
@Composable
private fun DeleteAreaDialog(ui: Ui, area: Area, onClose: () -> Unit, onMove: () -> Unit, onDeleted: (Undo) -> Unit) {
    val store = ui.store
    val inside = remember(store.data) { store.data.inside(area.id) }
    var isListed by remember { mutableStateOf(false) }
    val hasOther = store.openAreas.any { other -> store.data.placesAbove(other.id).none { it.id == area.id } }
    fun answer(delete: (Area) -> Undo) {
        onClose()
        onDeleted(delete(area))
    }
    ListDialog(t("¿Borrar «${area.name}»?", "Delete “${area.name}”?"), onClose) {
        Hint(t("Dentro hay ", "Inside there is ") + summary(inside, store) + t(". ¿Qué hago con ello?", ". What should happen to it?"))
        QuietButton(if (isListed) t("Ocultar la lista", "Hide the list") else t("Ver la lista", "See the list")) { isListed = !isListed }
        if (isListed) {
            for ((entity, depth) in inside.take(LISTED)) {
                val mark = if (entity is Action) "" else ": " + kindOf(entity).lowercase()
                Hint(entity.title.orEmpty() + mark, Modifier.padding(start = DETAIL_INDENT * depth))
            }
            if (inside.size > LISTED) Hint(t("Y ${inside.size - LISTED} más.", "And ${inside.size - LISTED} more."))
        }
        if (hasOther) {
            OptionRow(t("Moverlo a otra área", "Move it to another area"), t("Todo sigue como está, dentro de la que elijas.", "Everything stays as it is, inside the one you choose.")) { onMove() }
        }
        OptionRow(t("Dejarlo sin sitio", "Leave it without a place"), t("Se borra solo el área.", "Only the area is deleted.")) { answer(store::deletePlace) }
        OptionRow(
            t("Borrar también lo de dentro", "Delete what is inside too"),
            t("Todo va a la papelera, y allí queda 30 días.", "Everything goes to the trash, and stays there for 30 days."),
        ) { answer(store::deleteWithAll) }
    }
}

/** Longer than this, nobody would read it in a dialog. */
private const val LISTED = 100

/** How many there are of each kind, such as «3 acciones, 1 proyecto». */
private fun summary(inside: List<Inside>, store: AppStore): String {
    val all = inside.map { it.entity }
    val (routines, single) = all.filterIsInstance<Action>().partition { it.isRoutine }
    val (open, done) = single.partition { Agenda.isOpen(it, store.data.records) }
    fun count(n: Int, one: String, many: String) = if (n == 0) null else if (n == 1) "1 $one" else "$n $many"
    return listOfNotNull(
        count(open.size, t("acción abierta", "open action"), t("acciones abiertas", "open actions")),
        count(done.size, t("acción hecha", "done action"), t("acciones hechas", "done actions")),
        count(routines.size, t("rutina", "routine"), t("rutinas", "routines")),
        count(all.count { it is Goal }, t("objetivo", "goal"), t("objetivos", "goals")),
        count(all.count { it is Project }, t("proyecto", "project"), t("proyectos", "projects")),
        count(all.count { it is Area }, t("área", "area"), t("áreas", "areas")),
    ).joinToString()
}

/** Whether what the area now proposes is also for the actions that it already has. */
@Composable
private fun ApplyGainDialog(ui: Ui, area: Area, before: Gain, onClose: () -> Unit) {
    val store = ui.store
    val gain = area.gain ?: Gain()
    val (same, other) = store.askedByGain(area.id, before)
    ListDialog(t("¿También para las que ya hay?", "Also for the ones there are?"), onClose) {
        Hint(t("Las acciones nuevas suman: ", "New actions give: ") + describe(gain, store) + ".")
        if (other.isNotEmpty()) {
            Hint(
                if (other.size == 1) t("1 acción que ajustaste a mano no cambia.", "1 action that you set by hand does not change.")
                else t("${other.size} acciones que ajustaste a mano no cambian.", "${other.size} actions that you set by hand do not change."),
            )
        }
        OptionRow(
            if (same.size == 1) t("Aplicarlo a la que ya hay", "Apply it to the one there is") else t("Aplicarlo a las ${same.size} que ya hay", "Apply it to the ${same.size} there are"),
            t("Desde hoy. Lo ganado antes no cambia.", "From today. What was earned before does not change."),
        ) {
            onClose()
            ui.offerUndo(t("Aplicado", "Applied"), store.give(gain, same))
        }
        OptionRow(t("Solo a las nuevas", "Only to new ones")) { onClose() }
    }
}

@Composable
internal fun AskNewProject(ui: Ui, place: String?, onClose: () -> Unit) =
    AskDialog(t("Nombre del proyecto", "Name of the project"), help = t("Algo que se termina y necesita varias acciones.", "Something that finishes and needs several actions."), onClose = onClose) {
        val others = ui.store.data.projects.values.filter { p -> p.place == place }
        val project = Project(Database.newId(), it, ui.store.today, place, order = others.orderAfter { p -> p.order })
        ui.store.save(project)
        ui.nav.open(Route.ShowPlace(project.id))
    }

@Composable
internal fun AskNewGoal(ui: Ui, place: String?, onClose: () -> Unit) =
    AskDialog(t("¿Qué quieres lograr?", "What do you want to achieve?"), onClose = onClose) {
        val goal = Goal(Database.newId(), it, ui.store.today, place, order = ui.store.data.goals.values.orderAfter { g -> g.order })
        ui.store.save(goal)
        ui.nav.open(Route.ShowGoal(goal.id))
    }

/** One step up or down among what is on the same list. What cannot be done is not offered. */
@Composable
internal fun MenuScope.ItemsToMove(ui: Ui, one: Entity) {
    val list = ui.store.data.listWith(one)
    val at = list.indexOfFirst { it.id == one.id }
    fun to(new: Int) { ui.store.save(*moved(list, at, new).toTypedArray()) }
    if (at > 0) Item(t("Subir en la lista", "Move up")) { to(at - 1) }
    if (at in 0..<list.lastIndex) Item(t("Bajar en la lista", "Move down")) { to(at + 1) }
}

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
        ActionRow(
            action.name, noteInPlace(ui, action), false, { ui.touch(action) }, { ui.nav.open(Route.EditAction(action.id)) },
            atRight = AtRight(noteInPlace(ui, action, withDuration = false), action.minutes?.let(::duration)), opening = ui.opening(action.id),
        )
    }
    AddField(t("Añadir una acción", "Add an action")) { store.save(store.newAction(it, place)) }
    if (routines.isNotEmpty()) GroupHeader(t("Rutinas", "Routines"), "${routines.size}")
    for (action in routines) {
        OptionRow(action.name, noteInPlace(ui, action)) { ui.nav.open(Route.EditAction(action.id)) }
    }
    if (done.isNotEmpty()) {
        GroupHeader(t("Hechas", "Done"), "${done.size}", showDone) { showDone = !showDone }
        if (showDone) for (action in done) ActionRow(action.name, null, true, { store.reopen(action) }, { ui.nav.open(Route.EditAction(action.id)) }, opening = ui.opening(action.id))
    }
}

internal fun noteInPlace(ui: Ui, action: Action, withDuration: Boolean = true): String? {
    val status = action.statusAt(ui.store.today)
    return listOfNotNull(
        nameOf(status).takeIf { status != Status.ACTIVE },
        action.waitingFor.takeIf { status == Status.WAITING && it.isNotBlank() },
        (action.routineFor(ui.store.today) ?: action.routine.values.firstOrNull())?.let(::describe),
        action.due?.let { relativeDate(it, ui.store.today) },
        action.minutes?.takeIf { withDuration }?.let(::duration),
    ).joinToString(" · ").ifEmpty { null }
}
