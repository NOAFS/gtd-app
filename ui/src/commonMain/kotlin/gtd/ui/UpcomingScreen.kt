// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Agenda
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private const val DAYS = 14

/** To look ahead, and only to look: things are done from Today. */
@Composable
fun UpcomingScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    val today = store.today
    val days = remember(data, today) { data.agenda.upcoming(today, DAYS) }
    val later = remember(data, today) {
        val last = today.plus(DAYS, DateTimeUnit.DAY)
        data.actionsInPlace.filter { !it.isRoutine && it.due.let { due -> due != null && due > last } && Agenda.isOpen(it, data.records) }.sortedBy { it.due }
    }
    var appointments by remember { mutableStateOf(emptyMap<LocalDate, String>()) }
    ui.platform.calendar?.takeIf { store.showsAppointments }?.let { calendar ->
        WhileVisible(today) { appointments = days.associate { (day, _) -> day to textOf(calendar.appointments(day, store.hiddenCalendars), now = null) } }
    }
    val shown = days.filter { (day, list) -> list.isNotEmpty() || !appointments[day].isNullOrEmpty() }

    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Próximos días", "Coming days"))
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Hint(t("Sin contar lo que haces casi a diario.", "Leaving out what you do nearly every day.")) }
            if (shown.isEmpty() && later.isEmpty()) item { Empty(t("No hay nada con fecha", "There is nothing with a date")) }
            for ((day, list) in shown) {
                item(key = "$day") { GroupHeader(longDate(day).replaceFirstChar { it.uppercase() }, null) }
                appointments[day]?.takeIf { it.isNotEmpty() }?.let { item(key = "$day-appointments") { InBlock(true, list.isEmpty()) { Hint(it) } } }
                items(list.size, key = { "$day-${list[it].action.id}" }) { i ->
                    val p = list[i]
                    InBlock(i == 0 && appointments[day].isNullOrEmpty(), i == list.lastIndex) {
                        ValueRow(titleOf(p.action, p.variant), noteOf(p, day).orEmpty()) { ui.nav.open(Route.EditAction(p.action.id)) }
                    }
                }
            }
            if (later.isNotEmpty()) {
                item(key = "later") { GroupHeader(t("Más adelante", "Later"), "${later.size}") }
                items(later.size, key = { "later-${later[it].id}" }) { i ->
                    InBlock(i == 0, i == later.lastIndex) { ValueRow(later[i].name, relativeDate(later[i].due!!, today)) { ui.nav.open(Route.EditAction(later[i].id)) } }
                }
            }
        }
    }
}
