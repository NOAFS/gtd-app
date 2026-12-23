// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Pending

private enum class Filter { TIME, TAG, PLACE }

/** What can be done at any moment, for when there is some time to spare. */
@Composable
fun NextScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    var minutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var place by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Filter?>(null) }
    var options by remember { mutableStateOf<Action?>(null) }
    val all = remember(data, store.today) { data.agenda.next(store.today) }
    val next = all.filter { a ->
        (minutes == null || a.minutes?.let { it <= minutes!! } == true) &&
            (tag == null || a.tags[tag] == true) &&
            (place == null || data.placesAbove(a.place).any { it.id == place })
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "title") { ScreenTitle(nameOf(Tab.NEXT)) }
        if (data.captures.isNotEmpty()) {
            item(key = "inbox") {
                ValueRow(t("Bandeja", "Inbox"), t("${data.captures.size} por aclarar", "${data.captures.size} to clarify")) {
                    ui.nav.open(Route.Inbox)
                }
            }
        }
        if (all.isNotEmpty()) {
            item(key = "filters") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(minutes != null, { if (minutes == null) choosing = Filter.TIME else minutes = null }, {
                        Text(minutes?.let { t("Hasta ", "Up to ") + duration(it) } ?: t("Tiempo", "Time"))
                    })
                    if (data.tags.isNotEmpty()) {
                        FilterChip(tag != null, { if (tag == null) choosing = Filter.TAG else tag = null }, {
                            Text(tag?.let { "#" + data.tags[it]?.name.orEmpty() } ?: t("Etiqueta", "Tag"))
                        })
                    }
                    if (data.areas.isNotEmpty() || data.projects.isNotEmpty()) {
                        FilterChip(place != null, { if (place == null) choosing = Filter.PLACE else place = null }, {
                            Text(place?.let { nameOfPlace(data.place(it)) } ?: t("Sitio", "Place"))
                        })
                    }
                }
            }
        }
        if (next.isEmpty()) {
            item(key = "empty") {
                if (all.isEmpty()) {
                    Empty(
                        t("No hay acciones sin fecha", "There are no actions without a date"),
                        t("Lo que captures y aclares como acción aparecerá aquí.", "What you capture and clarify as an action will appear here."),
                    )
                } else {
                    Empty(t("Nada encaja con esos filtros", "Nothing fits those filters"))
                }
            }
        }
        items(next, key = { it.id }) { action ->
            ActionRow(action.name, noteOf(ui, action), false, { ui.touch(action) }, { options = action })
        }
    }

    options?.let { OptionsSheet(ui, Pending(it, null), onClose = { options = null }) }
    val close = { choosing = null }
    when (choosing) {
        Filter.TIME -> ListDialog(t("¿Cuánto tiempo tienes?", "How much time do you have?"), close) {
            for (n in listOf(5, 15, 30, 60)) {
                OptionRow(duration(n)) {
                    minutes = n
                    close()
                }
            }
        }
        Filter.TAG -> ListDialog(t("Etiqueta", "Tag"), close) {
            for (one in data.tags.values.sortedBy { it.name.lowercase() }) {
                OptionRow(one.name) {
                    tag = one.id
                    close()
                }
            }
        }
        Filter.PLACE -> PlaceDialog(ui, withNone = false, onClose = close) { place = it }
        null -> Unit
    }
}

/** Completes an action, or shows its steps if any is left. */
fun Ui.touch(action: Action) {
    if (action.steps.values.any { !it.done }) return nav.open(Route.EditAction(action.id))
    offerUndo(t("${action.name}, hecho", "${action.name}, done"), store.complete(Pending(action, null)))
}

private fun noteOf(ui: Ui, action: Action): String? = listOfNotNull(
    ui.store.data.place(action.place)?.let(::nameOfPlace),
    action.minutes?.let(::duration),
    action.due?.let { t("antes del ", "by ") + relativeDate(it, ui.store.today) },
    action.tags.keys.mapNotNull { id -> ui.store.data.tags[id]?.let { "#${it.name}" } }.joinToString(" ").ifEmpty { null },
).joinToString(" · ").ifEmpty { null }
