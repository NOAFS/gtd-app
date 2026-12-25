// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Entity
import gtd.core.Lasting
import gtd.core.actionsAt
import gtd.core.areasIn
import gtd.core.goalsIn
import gtd.core.log.Snapshot
import gtd.core.moved
import gtd.core.projectsIn

/** The lists of a place, or of what is in none, that the person can put in order. */
private fun Snapshot.listsOf(place: String?): List<Pair<String, List<Entity>>> {
    val (routines, single) = actionsAt(place).partition { it.isRoutine }
    return listOf(
        t("Áreas", "Areas") to areasIn(place),
        t("Objetivos", "Goals") to if (settings.goals) goalsIn(place) else emptyList(),
        t("Proyectos", "Projects") to projectsIn(place),
        t("Acciones", "Actions") to single.filter { Agenda.isOpen(it, records) },
        t("Rutinas", "Routines") to routines,
    ).filter { it.second.size > 1 }
}

internal fun Snapshot.hasOrder(place: String?): Boolean = listsOf(place).isNotEmpty()

/** Puts in order what is in a place or, without one, the areas and all that is in none. */
@Composable
fun ArrangeScreen(ui: Ui, id: String?) {
    val data = ui.store.data
    val place = data.place(id)
    val isGone = id != null && place == null
    LaunchedEffect(isGone) { if (isGone) ui.nav.back() }
    if (isGone) return
    Page(ui, t("Ordenar", "Put in order"), over = place?.name) {
        val lists = data.listsOf(id)
        if (lists.isEmpty()) Empty(t("No hay nada que ordenar", "There is nothing to put in order"))
        else Hint(t("Arrastra por las rayas de la derecha, o tócalas para subir y bajar.", "Drag by the lines on the right, or touch them to move up and down."))
        for ((title, list) in lists) {
            GroupHeader(title, null)
            Sortable(list, { it.id }, ::titleOf, { from, to -> ui.store.save(*moved(list, from, to).toTypedArray()) }) { _, one ->
                Text(titleOf(one), Modifier.weight(1f).padding(start = 20.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private fun titleOf(one: Entity): String = if (one is Action) one.name else (one as? Lasting)?.name.orEmpty()
