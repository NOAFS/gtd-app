// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
    var isLeavingOut by remember { mutableStateOf(false) }
    fun nameOf(id: String) = data.place(id)?.let(::nameOfPlace) ?: data.tags[id]?.let { "#${it.name}" }
    // What was deleted is dropped the next time that the order changes.
    val order = data.settings.taskOrder.filter { nameOf(it) != null }
    val never = data.settings.taskNever.filter { nameOf(it) != null }
    fun save(new: List<String>) = store.save(data.settings.copy(taskOrder = new))
    fun add(id: String) = store.save(data.settings.copy(taskOrder = order + id, taskNever = never.toSet() - id))

    Page(ui, t("Orden para la tarea del día", "Order for the task of the day")) {
        Hint(
            t(
                "Hoy te propondrá la tarea más antigua de lo primero de esta lista que tenga alguna. Tú decides si la eliges. Cuando no quede nada de la lista, propondrá lo más importante de lo demás y, después, lo que venza antes. Para ordenar, arrastra por las rayas.",
                "Today will offer the oldest task of the first thing in this list that has any. You decide whether to choose it. When nothing of the list is left, it will offer the most important of the rest and, then, what is due first. To put it in order, drag by the lines.",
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
            if (name.any { it.isLetterOrDigit() }) store.tag(name).id.let { if (it !in order) add(it) }
        }
        if (order.isNotEmpty()) SwitchRow(
            t("Seguir siempre el orden", "Always follow the order"),
            t("Apagado, propone antes la última tarea en la que avanzaste.", "When it is off, the last task that advanced is offered before."),
            data.settings.orderComesFirst,
        ) { store.save(data.settings.copy(orderComesFirst = it)) }
        if (order.isNotEmpty() || never.isNotEmpty()) {
            GroupHeader(t("No proponer nunca", "Never offer"), null)
            Hint(t("Lo que lleve algo de esto no se propone, aunque también tenga algo de la lista de arriba. Puedes elegirlo tú.", "What has any of this is not offered, even if it also has something of the list above. You can still choose it."))
            for (id in never.sortedBy { nameOf(it)!!.lowercase() }) Row(verticalAlignment = Alignment.CenterVertically) {
                val name = nameOf(id)!!
                Text(name, Modifier.weight(1f).padding(start = 20.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
                IconButton({ store.save(data.settings.copy(taskNever = never.toSet() - id)) }, Modifier.semantics { contentDescription = t("Quitar $name", "Remove $name") }) { CloseIcon() }
            }
            OptionRow(t("Elegir qué no se propone", "Choose what is not offered")) { isLeavingOut = true }
        }
    }
    if (isChoosing || isLeavingOut) ListDialog(if (isChoosing) t("Añadir", "Add") else t("No proponer nunca", "Never offer"), { isChoosing = false; isLeavingOut = false }) {
        fun choose(id: String) {
            if (isChoosing) add(id) else store.save(data.settings.copy(taskOrder = order - id, taskNever = never.toSet() + id))
            isChoosing = false
            isLeavingOut = false
        }
        val places = data.tree(withProjects = false).map { it.place.id } + data.tags.values.sortedBy { it.name.lowercase() }.map { it.id }
        val there = if (isChoosing) order else never
        for (id in places) if (id !in there) nameOf(id)?.let { OptionRow(it) { choose(id) } }
    }
}
