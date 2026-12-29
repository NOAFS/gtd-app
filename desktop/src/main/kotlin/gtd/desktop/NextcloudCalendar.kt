// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.Composable
import gtd.tasks.ServerCalendars
import gtd.ui.Appointment
import gtd.ui.CalendarName
import gtd.ui.PhoneCalendar
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalTime

/** A computer has no calendar that all its programs share, so the appointments are those of [calendars], in the server. */
class NextcloudCalendar(private val calendars: ServerCalendars, private val openPage: (String) -> Unit) : PhoneCalendar {
    override val source
        get() = t(
            "Se leen de los calendarios de tu Nextcloud y salen en Hoy. No se guardan en este ordenador ni se cambia nada en ellos.",
            "They are read from the calendars of your Nextcloud and appear in Today. They are not stored on this computer, and nothing in them is changed.",
        ) + if (calendars.isPossible) "" else " " + whenNotAllowed

    override val whenNotAllowed
        get() = t("Hace falta sincronizar con un Nextcloud. Se conecta en Ajustes, Datos y copias.", "It is necessary to synchronise with a Nextcloud. Connect it in Settings, Data and copies.")

    override val whenNone
        get() = t("No se ha encontrado ningún calendario visible en tu Nextcloud, o no hay conexión.", "No visible calendar was found in your Nextcloud, or there is no connection.")

    /** There is nothing to allow: the access to the server that the program already has is enough. */
    @Composable
    override fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit = { onAnswer(calendars.isPossible) }

    override suspend fun calendars() = withContext(Dispatchers.IO) { calendars.calendars().map { CalendarName(it.id, it.name, "Nextcloud") } }

    override suspend fun appointments(day: LocalDate, without: Set<String>): List<Appointment> = withContext(Dispatchers.IO) {
        val date = day.toJavaLocalDate()
        calendars.eventsByCalendar(date, without).map { (calendar, event) ->
            Appointment(
                event.name.ifEmpty { t("Cita sin nombre", "Appointment without a name") },
                event.from(date)?.toKotlinLocalTime(), event.to(date)?.toKotlinLocalTime(), calendar,
            )
        }
    }

    override fun open(day: LocalDate) {
        calendars.page(day.toJavaLocalDate())?.let(openPage)
    }
}
