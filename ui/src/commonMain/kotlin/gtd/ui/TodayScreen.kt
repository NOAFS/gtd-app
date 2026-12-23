// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Cadence
import gtd.core.Done
import gtd.core.Importance
import gtd.core.Pending
import gtd.core.Period
import gtd.core.at
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private enum class Group(val title: String) {
    TASK(Texts.TASK_OF_THE_DAY),
    ESSENTIAL(Texts.ESSENTIAL),
    IMPORTANT(Texts.IMPORTANT),
    IMPROVEMENT(Texts.IMPROVEMENT),
    WIDE(Texts.THIS_WEEK),
}

private fun groupOf(action: Action, day: LocalDate, isTaskOfTheDay: Boolean) = when {
    isTaskOfTheDay -> Group.TASK
    action.hasWideWindow(day) -> Group.WIDE
    action.importance == Importance.ESSENTIAL -> Group.ESSENTIAL
    action.importance == Importance.IMPORTANT -> Group.IMPORTANT
    else -> Group.IMPROVEMENT
}

private fun Action.hasWideWindow(day: LocalDate): Boolean {
    val routine = routine.at(day) ?: return false
    return routine.window != Period.DAY || routine.cadence is Cadence.Quota
}

@Composable
fun TodayScreen(store: AppStore, offerUndo: OfferUndo, goToNext: () -> Unit) {
    val day = store.shownDay
    val today = remember(store.data, day) { store.agenda.today(day) }
    val pending = today.pending.groupBy { groupOf(it.action, day, it.isTaskOfTheDay) }
    val done = today.done.groupBy { groupOf(it.action, day, it.isTaskOfTheDay) }
    var open by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var options by remember { mutableStateOf<Pending?>(null) }
    val isMinimum = day in store.data.settings.minimumDays

    fun complete(p: Pending) {
        val record = store.complete(p)
        offerUndo(Texts.done(p.action.name)) { store.undo(p.action.id, setOf(record.id)) }
    }

    fun LazyListScope.rows(group: Group) {
        val left = pending[group].orEmpty()
        val finished = done[group].orEmpty().filter { d -> left.none { it.action.id == d.action.id } }
        items(left.size, key = { "${group.name}-${left[it].action.id}" }) { i ->
            val p = left[i]
            ActionRow(titleOf(p.action, p.variant), noteOf(p, day), false, { complete(p) }, { options = p })
        }
        items(finished.size, key = { "${group.name}-${finished[it].action.id}" }) { i ->
            val d: Done = finished[i]
            ActionRow(titleOf(d.action, d.variant), null, true, { store.undo(d) })
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "date") { DateHeader(store, isMinimum) }

        val hasTask = pending[Group.TASK] != null || done[Group.TASK] != null
        if (hasTask) {
            item(key = "task") { GroupHeader(Texts.TASK_OF_THE_DAY, null) }
            rows(Group.TASK)
            item(key = "task-end") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
        } else if (day == store.today && store.agenda.next(day).isNotEmpty()) {
            item(key = "choose") {
                TextButton(goToNext, Modifier.padding(horizontal = 8.dp)) { Text(Texts.CHOOSE_TASK) }
            }
        }

        if (today.pending.isEmpty()) item(key = "nothing") { Empty(Texts.NOTHING_LEFT) }

        for (group in listOf(Group.ESSENTIAL, Group.IMPORTANT, Group.IMPROVEMENT, Group.WIDE)) {
            val left = pending[group].orEmpty().size
            val finished = done[group].orEmpty().size
            if (left + finished == 0) continue
            val closable = group != Group.ESSENTIAL
            val isOpen = !closable || group.name in open
            item(key = group.name) {
                GroupHeader(
                    group.title, Texts.count(finished, left + finished), isOpen,
                    onClick = if (!closable) null else {
                        { open = if (isOpen) open - group.name else open + group.name }
                    },
                )
            }
            if (isOpen) rows(group)
        }

        if (today.avoid.isNotEmpty()) {
            val isOpen = Texts.AVOID in open
            item(key = "avoid") {
                GroupHeader(Texts.AVOID, "${today.avoid.size}", isOpen) {
                    open = if (isOpen) open - Texts.AVOID else open + Texts.AVOID
                }
            }
            if (isOpen) {
                items(today.avoid.size, key = { "avoid-${today.avoid[it].action.id}" }) { i ->
                    val a = today.avoid[i]
                    AvoidRow(a.action.name, a.records.size) {
                        val record = store.happened(a)
                        offerUndo(Texts.noted(a.action.name)) { store.undo(a.action.id, setOf(record.id)) }
                    }
                }
            }
        }
    }

    options?.let { p -> OptionsSheet(store, p, offerUndo, onClose = { options = null }) }
}

@Composable
private fun DateHeader(store: AppStore, isMinimum: Boolean) {
    val day = store.shownDay
    val isToday = day == store.today
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 20.dp)) {
                Text(
                    if (isToday) Texts.TODAY else Texts.longDate(day).replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (isToday) {
                    Text(
                        Texts.longDate(day),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = { store.show(day.minus(1, DateTimeUnit.DAY)) },
                modifier = Modifier.semantics { contentDescription = Texts.PREVIOUS_DAY },
            ) { BackIcon() }
            if (!isToday) {
                IconButton(
                    onClick = { store.show(day.plus(1, DateTimeUnit.DAY)) },
                    modifier = Modifier.semantics { contentDescription = Texts.NEXT_DAY },
                ) { ForwardIcon() }
            }
            Box {
                IconButton(
                    onClick = { menu = true },
                    modifier = Modifier.semantics { contentDescription = Texts.OPTIONS },
                ) { MoreIcon() }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isMinimum) Texts.MINIMUM_DAY_OFF else Texts.MINIMUM_DAY) },
                        onClick = {
                            store.setMinimumDay(!isMinimum)
                            menu = false
                        },
                    )
                }
            }
        }
        if (!isToday) {
            TextButton({ store.show(store.today) }, Modifier.padding(horizontal = 8.dp)) { Text(Texts.BACK_TO_TODAY) }
        }
        if (isMinimum) {
            Text(
                Texts.MINIMUM_DAY_ON,
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun titleOf(action: Action, variant: String?) = if (variant == null) action.name else "${action.name} · $variant"

private fun noteOf(p: Pending, day: LocalDate): String? {
    val times = p.occasion?.times ?: 1
    val since = p.occasion?.start ?: p.action.due
    return listOfNotNull(
        since?.takeIf { p.late }?.let { Texts.since(it, day) },
        Texts.LAST_CHANCE.takeIf { p.lastChance },
        Texts.times(p.doneTimes, times).takeIf { times > 1 },
        p.action.minutes?.let(Texts::minutes),
    ).joinToString(" · ").ifEmpty { null }
}
