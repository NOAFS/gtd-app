// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** The day on screen, how to go to others, and what is worth knowing today. */
@Composable
internal fun DateHeader(ui: Ui) {
    val store = ui.store
    val day = store.shownDay
    val isToday = day == store.today
    var isRestAsked by remember { mutableStateOf(false) }
    var isDayAsked by remember { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f)
                    .clickable(role = Role.Button, onClickLabel = goToDateText()) { isDayAsked = true }
                    .heightIn(min = 48.dp).padding(start = 20.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                val date = longDate(day)
                Text(
                    if (isToday) nameOf(Tab.TODAY) else date.replaceFirstChar { it.uppercase() },
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (isToday) Text(date, style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
            DayArrow(t("Día anterior", "Previous day"), { store.show(day.minus(1, DateTimeUnit.DAY)) }, { isDayAsked = true }) { BackIcon() }
            DayArrow(
                if (isToday) t("Próximos días", "Coming days") else t("Día siguiente", "Next day"),
                { if (isToday) ui.nav.open(Route.Upcoming) else store.show(day.plus(1, DateTimeUnit.DAY)) },
                { isDayAsked = true },
            ) { ForwardIcon() }
            MoreMenu {
                Item(goToDateText()) { isDayAsked = true }
                Item(
                    if (store.isMinimumDay) t("Volver al día normal", "Back to a normal day")
                    else t("Día mínimo", "Minimum day"),
                ) { store.setMinimumDay(!store.isMinimumDay) }
                if (store.resting == null) Item(t("Descansar hasta…", "Rest until…")) { isRestAsked = true }
                Item(t("Buscar", "Search")) { ui.nav.open(Route.Search) }
                Item(t("Ajustes", "Settings")) { ui.nav.open(Route.Settings) }
            }
        }
        if (isDayAsked) DateDialog(day, onClose = { isDayAsked = false }, onPick = ui::goTo)
        if (isRestAsked) RestDialog(ui) { isRestAsked = false }
        store.resting?.let { now ->
            val until = now.back?.let { t(" hasta el ", " until ") + longDate(it) }.orEmpty()
            Text(
                store.describe(now.choice) + until + now.reason.let { if (it.isEmpty()) "" else " · $it" },
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow {
                QuietButton(t("Volver ya", "Come back now")) { store.endRest() }
                QuietButton(t("Cambiar el descanso", "Change the rest")) { isRestAsked = true }
            }
        }
        if (!isToday) QuietButton(t("Volver a hoy", "Back to today")) { store.show(store.today) }
        if (store.isMinimumDay) {
            Text(
                t("Día mínimo: solo lo esencial", "Minimum day: only the essential"),
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (isToday && remember(store.data, day) { store.review.isTimely }) {
            QuietButton(t("Toca la revisión semanal", "It is time for the weekly review")) { ui.nav.open(Tab.REVIEW) }
        }
        ui.platform.calendar?.takeIf { store.showsAppointments }?.let { AppointmentsLine(ui, it) }
        ui.platform.sync?.let { syncWarning(it.view, store.db.now()) }?.let { Warning(it) { ui.nav.open(Route.Sync) } }
        ui.platform.copies?.let { copiesWarning(it.view) }?.let { Warning(it) { ui.nav.open(Route.Copies) } }
    }
}

/** Something of the app itself that needs the person, without taking the place of what there is to do. */
@Composable
private fun Warning(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
