// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Goes to any day: today and those before are in Today, to correct them, and those to come are only to look at. */
internal fun Ui.goTo(day: LocalDate) {
    if (day <= store.today) {
        nav.open(Tab.TODAY)
        store.show(day)
        return
    }
    // From a day to come one goes back to the present, not to an earlier day seen before.
    store.show(store.today)
    if (nav.route is Route.ComingDay) nav.replace(Route.ComingDay(day)) else nav.open(Route.ComingDay(day))
}

internal fun goToDateText() = t("Ir a una fecha", "Go to a date")

/** An arrow that goes to the next day or the one before. Holding it chooses any other in a calendar. */
@Composable
internal fun DayArrow(name: String, onClick: () -> Unit, onHold: () -> Unit, icon: @Composable () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape)
        .combinedClickable(role = Role.Button, onLongClickLabel = goToDateText(), onLongClick = onHold, onClick = onClick)
        .semantics { contentDescription = name },
    contentAlignment = Alignment.Center,
) { icon() }

/** What is expected on one day to come, however far it is. */
@Composable
fun ComingDayScreen(ui: Ui, day: LocalDate) {
    val store = ui.store
    val today = store.today
    LaunchedEffect(day <= today) { if (day <= today) ui.goTo(day) }
    val expected = remember(store.data, day) { store.data.agenda.expectedOn(day) }
    var isDayAsked by remember { mutableStateOf(false) }
    var appointments by remember { mutableStateOf("") }
    ui.platform.calendar?.takeIf { store.showsAppointments }?.let { calendar ->
        WhileVisible(day) { appointments = textOf(calendar.appointments(day, store.hiddenCalendars), now = null) }
    }

    Column(Modifier.fillMaxSize()) {
        val year = if (day.year == today.year) "" else t(" de ${day.year}", " ${day.year}")
        TopBar(ui, longDate(day).replaceFirstChar { it.uppercase() } + year) {
            DayArrow(t("Día anterior", "Previous day"), { ui.goTo(day.minus(1, DateTimeUnit.DAY)) }, { isDayAsked = true }) { BackIcon() }
            DayArrow(t("Día siguiente", "Next day"), { ui.goTo(day.plus(1, DateTimeUnit.DAY)) }, { isDayAsked = true }) { ForwardIcon() }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "help") {
                Hint(t("Lo previsto con las fechas y rutinas que tienes ahora. Se marca cuando llegue el día.", "What is expected with the dates and routines you have now. It is marked when the day comes."))
            }
            if (appointments.isNotEmpty()) item(key = "appointments") { InBlock(isFirst = true, isLast = true) { Hint(appointments) } }
            if (expected.isEmpty()) item(key = "empty") { Empty(t("No hay nada previsto", "Nothing is expected")) }
            val (routines, once) = expected.partition { it.action.isRoutine }
            for ((title, list) in listOf(t("Con fecha", "With a date") to once, t("Rutinas", "Routines") to routines)) {
                if (list.isEmpty()) continue
                item(key = title) { GroupHeader(title, "${list.size}") }
                items(list.size, key = { list[it].action.id }) { i ->
                    val p = list[i]
                    InBlock(i == 0, i == list.lastIndex) {
                        ValueRow(p.action.name, noteOf(p, day).orEmpty()) { ui.nav.open(Route.EditAction(p.action.id)) }
                    }
                }
            }
        }
    }
    if (isDayAsked) DateDialog(day, onClose = { isDayAsked = false }, onPick = ui::goTo)
}
