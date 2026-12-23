// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** The phone's own calendar. It is only read, and nothing from it is stored or synchronised. */
interface PhoneCalendar {
    /** Asks for permission to read it, if it is missing, and says whether there is. */
    @Composable fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit

    /** What [day] has, or nothing without permission. */
    suspend fun appointments(day: LocalDate): List<Appointment>

    /** Opens the person's calendar app on [day]. */
    fun open(day: LocalDate)
}

/** [from] is null when it takes the whole day or comes from the day before. */
data class Appointment(val name: String, val from: LocalTime?, val to: LocalTime?)

/** Those that have not ended at [now], or all of them if it is null, in one line. */
internal fun textOf(appointments: List<Appointment>, now: LocalTime?): String =
    appointments.filter { now == null || it.to == null || it.to > now }
        .sortedWith(compareBy({ it.from != null }, { it.from }, { it.name }))
        .joinToString(" · ") { listOfNotNull(it.from?.let(::shortTime), it.name).joinToString(" ") }

internal fun shortTime(time: LocalTime) = "${time.hour}:${time.minute.toString().padStart(2, '0')}"

@Composable
fun AppointmentsLine(ui: Ui, calendar: PhoneCalendar) {
    val store = ui.store
    val day = store.shownDay
    var text by remember(day) { mutableStateOf("") }
    // They can change in another app, so they are read again while they are on screen.
    WhileVisible(day) {
        while (true) {
            text = textOf(calendar.appointments(day), store.time.takeIf { it.date == day }?.time)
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
