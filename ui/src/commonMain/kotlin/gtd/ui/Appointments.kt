// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/** The phone's own calendar, or that of the server on a computer. It is only read, and nothing from it is stored or synchronised. */
interface PhoneCalendar {
    /** Where the appointments come from. */
    val source: String
        get() = t("Se leen del calendario de este teléfono y salen en Hoy. No se guardan ni se envían.", "They are read from the calendar of this phone and appear in Today. They are not stored or sent.")

    /** What to do if there is no permission. */
    val whenNotAllowed: String
        get() = t("Falta el permiso de calendario. Se da en los ajustes de Android.", "The calendar permission is missing. It is in the settings of Android.")

    /** What is said if there are no calendars. */
    val whenNone: String
        get() = t("Este teléfono no tiene ningún calendario visible.", "This phone has no visible calendar.")

    /** Asks for permission to read it, if it is missing, and says whether there is. */
    @Composable fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit

    /** The ones that the person has not hidden in their calendar app. */
    suspend fun calendars(): List<CalendarName>

    /** What [day] has, except in the calendars [without], or nothing without permission. */
    suspend fun appointments(day: LocalDate, without: Set<String>): List<Appointment>

    /** The same for each day from [first] to [last] that has something. */
    suspend fun appointments(first: LocalDate, last: LocalDate, without: Set<String>): Map<LocalDate, List<Appointment>> =
        generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= last }.toList()
            .associateWith { appointments(it, without) }.filterValues { it.isNotEmpty() }

    /** Opens the person's calendar app on [day]. */
    fun open(day: LocalDate)
}

/** [account] tells apart two calendars with the same name. */
data class CalendarName(val id: String, val name: String, val account: String)

/** [from] is null when it takes the whole day or comes from the day before. [calendar] is the name of the one it is in. */
data class Appointment(val name: String, val from: LocalTime?, val to: LocalTime?, val calendar: String = "")

/** Those that have not ended at [now], or all of them if it is null, in one line. */
internal fun textOf(appointments: List<Appointment>, now: LocalTime?): String =
    appointments.filter { now == null || it.to == null || it.to > now }
        .sortedWith(compareBy({ it.from != null }, { it.from }, { it.name }))
        .joinToString(" · ") { listOfNotNull(it.from?.let(::shortTime), it.name).joinToString(" ") }

fun shortTime(time: LocalTime) = "${time.hour}:${time.minute.toString().padStart(2, '0')}"

@Composable
fun AppointmentsLine(ui: Ui, calendar: PhoneCalendar) {
    val store = ui.store
    val day = store.shownDay
    var text by remember(day) { mutableStateOf("") }
    // They can change in another app, so they are read again while they are on screen.
    WhileVisible(day to store.hiddenCalendars) {
        store.meetCalendars(calendar::calendars)
        while (true) {
            text = textOf(calendar.appointments(day, store.hiddenCalendars), store.time.takeIf { it.date == day }?.time)
            delay(60_000)
        }
    }
    if (text.isEmpty()) return
    Text(
        text,
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = t("Abrir el calendario", "Open the calendar")) { calendar.open(day) }
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** After asking for permission to read [calendar], with the answer. */
internal fun Ui.showAppointments(calendar: PhoneCalendar, isAllowed: Boolean) {
    if (!isAllowed) {
        store.showAppointments(false)
        return say(calendar.whenNotAllowed)
    }
    launch {
        store.hideAsOthers(calendar.calendars())
        store.showAppointments(true)
    }
}

/** On a new device, asks once whether it shows the appointments of its calendars as the others do. */
@Composable
internal fun OfferAppointments(ui: Ui, calendar: PhoneCalendar) {
    val turnOn = calendar.rememberPermission { ui.showAppointments(calendar, it) }
    AlertDialog(
        onDismissRequest = ui.store::answerAppointments,
        title = { Text(t("¿Ver aquí también tus citas?", "Do you want your appointments here too?")) },
        text = {
            Text(
                here(
                    "En tu otro aparato, Hoy enseña las citas del calendario. Este teléfono puede hacer lo mismo con los suyos. Se cambia en Ajustes, Funciones.",
                    "On your other device, Today shows the appointments of the calendar. This phone can do the same with its own. You can change it in Settings, Features.",
                ),
            )
        },
        confirmButton = {
            TextButton({
                ui.store.answerAppointments()
                turnOn()
            }) { Text(t("Sí", "Yes")) }
        },
        dismissButton = { TextButton(ui.store::answerAppointments) { Text(t("No", "No")) } },
    )
}

/** Which calendars appear on this phone, in Today and in the calendar. */
@Composable
internal fun CalendarsDialog(ui: Ui, calendar: PhoneCalendar, onClose: () -> Unit) {
    var all by remember { mutableStateOf<List<CalendarName>?>(null) }
    LaunchedEffect(Unit) { all = calendar.calendars() }
    val found = all ?: return
    ListDialog(t("Calendarios", "Calendars"), onClose, closeText = t("Listo", "Done")) {
        if (found.isEmpty()) Hint(calendar.whenNone)
        for (one in found) {
            SwitchRow(one.name, one.account.takeIf { it != one.name }, one.id !in ui.store.hiddenCalendars) { ui.store.showCalendar(one.id, it, found) }
        }
    }
}
