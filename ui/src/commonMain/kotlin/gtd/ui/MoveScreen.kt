// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import gtd.core.Area
import gtd.core.todoist.ImportPlan
import gtd.data.Database

private enum class MoveQuestion { PLACE, NEW_AREA }

/** Chooses several of the actions in [from], or without a place, to put them somewhere else together. */
@Composable
fun MoveScreen(ui: Ui, from: String?) {
    val store = ui.store
    val data = store.data
    val all = remember(data, from) { data.movableFrom(from) }
    var marked by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var asking by remember { mutableStateOf<MoveQuestion?>(null) }
    // Another phone may have moved or deleted some.
    val chosen = all.filter { it.id in marked }
    val isEmpty = all.isEmpty()
    LaunchedEffect(isEmpty) { if (isEmpty) ui.nav.back() }

    fun move(to: String?, created: Area? = null) {
        val name = created?.name ?: nameOfPlace(data.place(to))
        val undo = store.move(chosen, to, created)
        marked = emptySet()
        ui.offerUndo(if (chosen.size == 1) t("1 movida a $name", "1 moved to $name") else t("${chosen.size} movidas a $name", "${chosen.size} moved to $name"), undo)
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Mover varias", "Move several"))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            @Composable
            fun Several(name: String, ids: Set<String>) {
                val isOn = marked.containsAll(ids)
                FilterChip(isOn, { marked = if (isOn) marked - ids else marked + ids }, { Text("$name (${ids.size})") })
            }
            Several(t("Todas", "All"), all.mapTo(HashSet()) { it.id })
            for (tag in data.tags.values.sortedBy { it.name.lowercase() }) {
                val ids = all.filter { it.tags[tag.id] == true }.mapTo(HashSet()) { it.id }
                if (ids.isNotEmpty()) Several("#${tag.name}", ids)
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(all, key = { it.id }) { action ->
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(action.id in marked, role = Role.Checkbox) { marked = if (it) marked + action.id else marked - action.id }
                        .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Checkbox(action.id in marked, null)
                    Column(Modifier.weight(1f)) {
                        Text(action.name, style = MaterialTheme.typography.bodyLarge)
                        noteInPlace(ui, action)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        MainButton(
            if (chosen.isEmpty()) t("Elige qué mover", "Choose what to move") else t("Mover ${chosen.size}", "Move ${chosen.size}"),
            enabled = chosen.isNotEmpty(),
        ) { asking = MoveQuestion.PLACE }
    }

    val close = { asking = null }
    when (asking) {
        MoveQuestion.PLACE -> PlaceDialog(ui, withNone = from != null, onNew = { asking = MoveQuestion.NEW_AREA }, onClose = close) { move(it) }
        MoveQuestion.NEW_AREA -> {
            // Those chosen by their tag nearly always go to an area called the same.
            val shared = chosen.map { it.tags.filterValues { on -> on }.keys }.reduceOrNull { a, b -> a intersect b }?.singleOrNull()
            AskDialog(
                t("Nombre del área", "Name of the area"),
                shared?.let { data.tags[it] }?.let { ImportPlan.areaName(it.name) }.orEmpty(), onClose = close,
            ) { name ->
                val area = Area(Database.newId(), name, order = (data.areas.values.maxOfOrNull { it.order } ?: 0.0) + 1)
                move(area.id, area)
            }
        }
        null -> Unit
    }
}
