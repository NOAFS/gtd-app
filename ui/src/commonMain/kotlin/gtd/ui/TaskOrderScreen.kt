// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.tree

/** The areas and tags from which Today offers a task, the first ones first. */
@Composable
fun TaskOrderScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    var isChoosing by remember { mutableStateOf(false) }
    fun nameOf(id: String) = data.place(id)?.let(::nameOfPlace) ?: data.tags[id]?.let { "#${it.name}" }
    // What was deleted is dropped the next time that the order changes.
    val order = data.settings.taskOrder.filter { nameOf(it) != null }
    fun save(new: List<String>) = store.save(data.settings.copy(taskOrder = new))

    Page(ui, t("Orden para la tarea del día", "Order for the task of the day")) {
        Hint(
            t(
                "Hoy te propondrá la tarea más antigua de lo primero de esta lista que tenga alguna. Tú decides si la eliges. Lo que no esté aquí no se propone. Para ordenar, arrastra por las rayas.",
                "Today will offer the oldest task of the first thing in this list that has any. You decide whether to choose it. What is not here is not offered. To put it in order, drag by the lines.",
            ),
        )
        NewBlock()
        Sortable(order, { it }, { nameOf(it)!! }, { from, to -> save(order.toMutableList().apply { add(to, removeAt(from)) }) }) { i, id ->
            val name = nameOf(id)!!
            Text("${i + 1}. $name", Modifier.weight(1f).padding(start = 20.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
            IconButton({ save(order - id) }, Modifier.semantics { contentDescription = t("Quitar $name", "Remove $name") }) { CloseIcon() }
        }
        OptionRow(t("Añadir un área o una etiqueta", "Add an area or a tag")) { isChoosing = true }
        AddField(t("Nueva etiqueta", "New tag")) { name ->
            if (name.any { it.isLetterOrDigit() }) store.tag(name).id.let { if (it !in order) save(order + it) }
        }
    }
    if (isChoosing) ListDialog(t("Añadir", "Add"), { isChoosing = false }) {
        fun add(id: String) {
            isChoosing = false
            save(order + id)
        }
        val places = data.tree(withProjects = false).map { it.place.id } + data.tags.values.sortedBy { it.name.lowercase() }.map { it.id }
        for (id in places) if (id !in order) nameOf(id)?.let { OptionRow(it) { add(id) } }
    }
}
