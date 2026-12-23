// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Entity
import gtd.core.Project
import gtd.core.Status
import gtd.core.at
import gtd.core.log.Snapshot
import gtd.data.Database

fun nameOfPlace(place: Entity?): String = when (place) {
    is Area -> place.name
    is Project -> place.name
    else -> t("Sin sitio", "No place")
}

/** An area or project and how deep it is inside others. */
class Nested(val place: Entity, val depth: Int)

private fun statusOf(place: Entity, ui: Ui) =
    (if (place is Project) place.status else (place as Area).status).at(ui.store.today) ?: Status.ACTIVE

/** Areas with what they contain below them. Those that lost their area are at the top. */
fun Snapshot.tree(withProjects: Boolean = true): List<Nested> {
    val found = ArrayList<Nested>()
    val seen = HashSet<String>()
    fun add(area: Area, depth: Int) {
        if (!seen.add(area.id)) return
        found += Nested(area, depth)
        if (withProjects) projects.values.filter { it.place == area.id }.sortedBy { it.order }.forEach { found += Nested(it, depth + 1) }
        areas.values.filter { it.parent == area.id }.sortedBy { it.order }.forEach { add(it, depth + 1) }
    }
    areas.values.filter { it.parent == null || it.parent !in areas }.sortedBy { it.order }.forEach { add(it, 0) }
    // Two phones may have put areas inside each other. Show them rather than hide them.
    areas.values.forEach { add(it, 0) }
    if (withProjects) {
        projects.values.filter { it.place == null || it.place !in areas }.sortedBy { it.order }.forEach { found += Nested(it, 0) }
    }
    return found
}

@Composable
fun PlaceDialog(
    ui: Ui,
    withNone: Boolean = true,
    withProjects: Boolean = true,
    without: String? = null,
    onClose: () -> Unit,
    onChoose: (String?) -> Unit,
) = ListDialog(t("Sitio", "Place"), onClose) {
    fun choose(id: String?) {
        onClose()
        onChoose(id)
    }
    if (withNone) OptionRow(t("Sin sitio", "No place")) { choose(null) }
    val data = ui.store.data
    for (n in data.tree(withProjects)) {
        if (statusOf(n.place, ui) == Status.CLOSED || data.placesAbove(n.place.id).any { it.id == without }) continue
        Row(Modifier.padding(start = (n.depth * 16).dp)) { OptionRow(nameOfPlace(n.place)) { choose(n.place.id) } }
    }
}

@Composable
fun AreasScreen(ui: Ui) {
    val data = ui.store.data
    var isNaming by remember { mutableStateOf(false) }
    val tree = remember(data) { data.tree() }
    val (closed, open) = tree.partition { statusOf(it.place, ui) == Status.CLOSED }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ScreenTitle(nameOf(Tab.AREAS)) }
                IconButton(
                    { ui.nav.open(Route.Search) },
                    Modifier.semantics { contentDescription = t("Buscar", "Search") },
                ) { SearchIcon() }
                MoreMenu {
                    Item(t("Nueva área", "New area")) { isNaming = true }
                    Item(t("Etiquetas", "Tags")) { ui.nav.open(Route.Tags) }
                    Item(t("Papelera", "Trash")) { ui.nav.open(Route.Trash) }
                }
            }
        }
        if (tree.isEmpty()) {
            item(key = "empty") {
                Empty(
                    t("Todavía no hay áreas", "There are no areas yet"),
                    t(
                        "Un área es una parte de tu vida que no se termina, como la salud o la casa.",
                        "An area is a part of your life that never finishes, such as health or home.",
                    ),
                )
            }
        }
        items(open, key = { it.place.id }) { PlaceRow(ui, it) }
        item(key = "new") { QuietButton(t("Nueva área", "New area")) { isNaming = true } }
        if (closed.isNotEmpty()) {
            item(key = "closed") { GroupHeader(t("Cerrados", "Closed"), "${closed.size}") }
            items(closed, key = { it.place.id }) { PlaceRow(ui, Nested(it.place, 0)) }
        }
    }
    if (isNaming) {
        AskDialog(t("Nombre del área", "Name of the area"), onClose = { isNaming = false }) { name ->
            val area = Area(Database.newId(), name, order = (data.areas.values.maxOfOrNull { it.order } ?: 0.0) + 1)
            ui.store.save(area)
            ui.nav.open(Route.ShowPlace(area.id))
        }
    }
}

@Composable
private fun PlaceRow(ui: Ui, nested: Nested) {
    val place = nested.place
    val status = statusOf(place, ui)
    val note = when {
        status == Status.PAUSED || status == Status.WAITING -> nameOf(status)
        place is Area -> place.direction.ifBlank { null }
        place is Project && status == Status.ACTIVE -> {
            val open = ui.store.data.actions.values.filter { it.place == place.id && Agenda.isOpen(it, ui.store.data.records) }
                .sortedBy { it.order }
            open.firstOrNull()?.name ?: t("Sin siguiente acción", "No next action")
        }
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { ui.nav.open(Route.ShowPlace(place.id)) }
            .heightIn(min = 52.dp)
            .padding(start = (20 + nested.depth * 20).dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Text(
            nameOfPlace(place),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (place is Area) FontWeight.SemiBold else null,
        )
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
