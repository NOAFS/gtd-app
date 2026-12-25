// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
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
                "Hoy te propondrá la tarea más antigua de lo primero de esta lista que tenga alguna. Tú decides si la eliges. Lo que no esté aquí no se propone.",
                "Today will offer the oldest task of the first thing in this list that has any. You decide whether to choose it. What is not here is not offered.",
            ),
        )
        NewBlock()
        order.forEachIndexed { i, id ->
            val name = nameOf(id)!!
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. $name", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                fun moveTo(at: Int) = save(order.toMutableList().apply { add(at, removeAt(i)) })
                // Both are always there, so that they are in the same place in every row.
                IconButton({ moveTo(i - 1) }, Modifier.semantics { contentDescription = t("Subir $name", "Move $name up") }, i > 0) { ExpandIcon(true) }
                IconButton({ moveTo(i + 1) }, Modifier.semantics { contentDescription = t("Bajar $name", "Move $name down") }, i < order.lastIndex) { ExpandIcon(false) }
                IconButton({ save(order - id) }, Modifier.semantics { contentDescription = t("Quitar $name", "Remove $name") }) { CloseIcon() }
            }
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
