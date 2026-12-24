// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.sync.Problem

// What the screens that leave something in the server without encryption have in common.

/** Whether the server is being asked for something, and how to ask it. */
internal class ServerWork {
    var isWorking by mutableStateOf(false)
        private set

    /** Says what went wrong, if anything did. */
    fun run(ui: Ui, work: suspend () -> Problem?) {
        isWorking = true
        ui.launch {
            try {
                work()?.let { ui.say(explain(it)) }
            } finally {
                isWorking = false
            }
        }
    }
}

/** Who will be able to read it. It stands out, because it is the price of turning this on. */
@Composable
internal fun NotEncrypted(text: String) = Surface(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer,
) { Text(text, Modifier.padding(16.dp)) }

/** Chooses the outermost areas that are kept out. Nothing appears if there are no areas. */
@Composable
internal fun PrivateAreas(ui: Ui, chosen: Set<String>, onChange: (Set<String>) -> Unit) {
    val data = ui.store.data
    val areas = data.areas.values.filter { data.place(it.parent) == null }.sortedBy { it.order }
    if (areas.isEmpty()) return
    GroupHeader(t("Áreas que no se comparten", "Areas that are not shared"), null)
    Choices(areas.map { it.id to it.name }, { it in chosen }) { onChange(if (it in chosen) chosen - it else chosen + it) }
}
