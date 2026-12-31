// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.NextFilter
import gtd.core.Pending
import gtd.core.fits

private enum class Asked { GROUPING, TIME, TAG, PLACE }

/** What can be done at any moment, for when there is some time to spare. */
@Composable
fun NextScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    var minutes by rememberSaveable { mutableStateOf<Int?>(null) }
    // Of each tag that filters, whether only those that have it are shown, or they are hidden.
    var tagFilter by rememberSaveable { mutableStateOf(emptyMap<String, Boolean>()) }
    var place by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Asked?>(null) }
    var options by remember { mutableStateOf<Action?>(null) }
    var pausedOptions by remember { mutableStateOf<Action?>(null) }
    var isPausedOpen by rememberSaveable { mutableStateOf(false) }
    // What is closed is only for a while: something not seen here would be forgotten.
    var closed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val all = remember(data, store.today) { data.agenda.next(store.today) }
    val allPaused = remember(data, store.today) { data.agenda.nextPaused(store.today) }
    val tags = tagFilter.filterKeys { it in data.tags }
    fun turn(tag: String) {
        tagFilter = when (tags[tag]) {
            null -> tags + (tag to true)
            true -> tags + (tag to false)
            false -> tags - tag
        }
    }
    val shown = tags.filterValues { it }.keys
    val hidden = tags.filterValues { !it }.keys
    val filter = NextFilter(minutes, shown, hidden, place)
    val next = all.filter { data.fits(it, filter) }
    val paused = allPaused.filter { data.fits(it, filter) }

    val grouping = store.grouping.takeIf { it in data.groupings } ?: Grouping.NONE
    val groups = remember(data, next, grouping, shown) { store.groupsOf(next, grouping, shown) }
    val pausedGroups = remember(data, paused, grouping, shown) { store.groupsOf(paused, grouping, shown) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "title") {
            TabTitle(ui, Tab.NEXT) { SearchButton(ui) }
        }
        if (store.waiting > 0) {
            item(key = "inbox") {
                ValueRow(t("Bandeja", "Inbox"), t("${store.waiting} por aclarar", "${store.waiting} to clarify")) {
                    ui.nav.open(Route.Inbox)
                }
            }
        }
        if (all.isNotEmpty() || allPaused.isNotEmpty()) {
            item(key = "filters") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(grouping != Grouping.NONE, { choosing = Asked.GROUPING }, {
                        Text(if (grouping == Grouping.NONE) t("Agrupar", "Group") else nameOf(grouping))
                    })
                    FilterChip(minutes != null, { if (minutes == null) choosing = Asked.TIME else minutes = null }, {
                        Text(minutes?.let { t("Hasta ", "Up to ") + duration(it) } ?: t("Tiempo", "Time"))
                    })
                    if (data.tags.isNotEmpty()) {
                        for ((tag, isShown) in tags) TagChip("#" + data.tags.getValue(tag).name, isShown) { turn(tag) }
                        FilterChip(false, { choosing = Asked.TAG }, { Text(if (tags.isEmpty()) t("Etiquetas", "Tags") else t("Más etiquetas", "More tags")) })
                    }
                    if (data.areas.isNotEmpty() || data.projects.isNotEmpty()) {
                        FilterChip(place != null, { if (place == null) choosing = Asked.PLACE else place = null }, {
                            Text(place?.let { nameOfPlace(data.place(it)) } ?: t("Sitio", "Place"))
                        })
                    }
                }
            }
        }
        if (next.isEmpty()) {
            item(key = "empty") {
                if (all.isEmpty() && paused.isNotEmpty()) {
                    Empty(t("Lo que hay aquí está en pausa", "What is here is paused"))
                } else if (all.isEmpty() && allPaused.isEmpty()) {
                    Empty(
                        t("No hay acciones sin fecha", "There are no actions without a date"),
                        t("Lo que captures y aclares como acción aparecerá aquí.", "What you capture and clarify as an action will appear here."),
                    )
                } else {
                    Empty(t("Nada encaja con esos filtros", "Nothing fits those filters"))
                }
            }
        }
        if (next.isNotEmpty()) for (group in groups) {
            val id = "$grouping-${group.id}"
            val isOpen = id !in closed
            if (grouping != Grouping.NONE) item(key = id) {
                GroupHeader(group.title, "${group.actions.size}", isOpen) { closed = if (isOpen) closed + id else closed - id }
            }
            if (isOpen) items(group.actions.size, key = { "$id-${group.actions[it].id}" }) { i ->
                val action = group.actions[i]
                InBlock(i == 0, i == group.actions.lastIndex) {
                    ActionRow(action.name, noteOf(ui, action, without = group.id), false, { ui.touch(action) }, { options = action }, atRight = AtRight(noteOf(ui, action, group.id, withDuration = false), action.minutes?.let(::duration)), opening = ui.opening(action.id))
                }
            }
        }
        if (paused.isNotEmpty()) {
            item(key = "paused") { GroupHeader(pausedText(), "${paused.size}", isPausedOpen) { isPausedOpen = !isPausedOpen } }
            if (isPausedOpen) for (group in pausedGroups) {
                val id = "paused-$grouping-${group.id}"
                val isOpen = id !in closed
                if (grouping != Grouping.NONE) item(key = id) {
                    GroupHeader(group.title, "${group.actions.size}", isOpen, isInside = true) { closed = if (isOpen) closed + id else closed - id }
                }
                if (isOpen) items(group.actions.size, key = { "$id-${group.actions[it].id}" }) { i ->
                    val action = group.actions[i]
                    InBlock(i == 0, i == group.actions.lastIndex) {
                        ActionRow(action.name, noteOf(ui, action, without = group.id), false, { ui.touch(action) }, { pausedOptions = action }, atRight = AtRight(noteOf(ui, action, group.id, withDuration = false), action.minutes?.let(::duration)), opening = ui.opening(action.id))
                    }
                }
            }
        }
    }

    options?.let { OptionsSheet(ui, Pending(it, null), onClose = { options = null }) }
    pausedOptions?.let { OptionsSheet(ui, Pending(it, null), isPaused = true, onClose = { pausedOptions = null }) }
    val close = { choosing = null }
    when (choosing) {
        Asked.GROUPING -> ListDialog(t("Agrupar", "Group"), close) {
            for (one in data.groupings) {
                OptionRow(nameOf(one)) {
                    store.groupBy(one)
                    close()
                }
            }
        }
        Asked.TIME -> ListDialog(t("¿Cuánto tiempo tienes?", "How much time do you have?"), close) {
            for (n in listOf(5, 15, 30, 60)) {
                OptionRow(duration(n)) {
                    minutes = n
                    close()
                }
            }
        }
        Asked.TAG -> ListDialog(t("Etiquetas", "Tags"), close, closeText = t("Listo", "Done")) {
            Text(
                t("Un toque muestra solo esas. Otro las oculta. El tercero quita el filtro.", "One touch shows only those. Another hides them. The third removes the filter."),
                Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in data.tags.values.sortedBy { it.name.lowercase() }) TagChip(one.name, tags[one.id]) { turn(one.id) }
            }
        }
        Asked.PLACE -> PlaceDialog(ui, withNone = false, onClose = close) { place = it }
        null -> Unit
    }
}

/** A tag that filters: only those that have it, none of them, or neither. It is told apart without its colour. */
@Composable
private fun TagChip(name: String, isShown: Boolean?, onClick: () -> Unit) = FilterChip(
    isShown == true, onClick,
    { Text(name, textDecoration = if (isShown == false) TextDecoration.LineThrough else null) },
    Modifier.semantics {
        stateDescription = when (isShown) {
            true -> t("Solo estas", "Only these")
            false -> t("Ocultas", "Hidden")
            null -> t("Sin filtro", "No filter")
        }
    },
    leadingIcon = isShown?.let { { if (it) CheckIcon() else MinusIcon() } },
)

/** Completes something, or shows its steps if any is left. */
fun Ui.touch(pending: Pending) {
    if (pending.action.steps.values.any { !it.done }) nav.open(Route.EditAction(pending.action.id)) else complete(pending)
}

fun Ui.touch(action: Action) = touch(Pending(action, null))

/** What the title of its group already says, the place or tag [without], is left out. */
private fun noteOf(ui: Ui, action: Action, without: String, withDuration: Boolean = true): String? = listOfNotNull(
    ui.store.data.place(action.place)?.takeIf { it.id != without }?.let(::nameOfPlace),
    action.minutes?.takeIf { withDuration }?.let(::duration),
    action.due?.let { t("antes del ", "by ") + relativeDate(it, ui.store.today) },
    action.tags.keys.filter { it != without }.mapNotNull { id -> ui.store.data.tags[id]?.let { "#${it.name}" } }.joinToString(" ").ifEmpty { null },
).joinToString(" · ").ifEmpty { null }
