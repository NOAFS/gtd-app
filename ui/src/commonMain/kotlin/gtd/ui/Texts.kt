// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

/** Every text on screen, in one place so that it can be translated. */
object Texts {
    const val TODAY = "Hoy"
    const val NEXT = "Siguientes"
    const val INBOX = "Bandeja"
    const val CAPTURE = "Capturar"
    const val TASK_OF_THE_DAY = "Tarea del día"
    const val CHOOSE_TASK = "Elegir la tarea del día"
    const val CHOOSE_AS_TASK = "Elegir como tarea del día"
    const val REMOVE_AS_TASK = "Quitar como tarea del día"
    const val ESSENTIAL = "Esencial"
    const val IMPORTANT = "Importante"
    const val IMPROVEMENT = "Mejora"
    const val THIS_WEEK = "Con más margen"
    const val AVOID = "Evitar"
    const val MINIMUM_DAY = "Día mínimo"
    const val MINIMUM_DAY_ON = "Día mínimo: solo lo esencial"
    const val MINIMUM_DAY_OFF = "Volver al día normal"
    const val NOTHING_LEFT = "Nada más por hoy"
    const val NOTHING_NEXT = "No hay acciones sin fecha"
    const val NOTHING_NEXT_HELP = "Lo que captures y aclares como acción aparecerá aquí."
    const val INBOX_EMPTY = "La bandeja está vacía"
    const val INBOX_EMPTY_HELP = "Lo que captures esperará aquí hasta que decidas qué es."
    const val UNDO = "Deshacer"
    const val ONLY_THIS_TIME = "Solo cambia esta vez"
    const val TOMORROW = "Mañana"
    const val WEEKEND = "El sábado"
    const val OTHER_DATE = "Otra fecha"
    const val NOT_THIS_TIME = "Esta vez no"
    const val ACCEPT = "Aceptar"
    const val CANCEL = "Cancelar"
    const val CLOSE = "Cerrar"
    const val SAVE = "Guardar"
    const val SAVE_AND_ANOTHER = "Guardar y escribir otra"
    const val CAPTURE_HINT = "¿Qué tienes en la cabeza?"
    const val WHAT_IS_IT = "¿Qué es?"
    const val AN_ACTION = "Una acción"
    const val SOMEDAY = "Algún día"
    const val ALREADY_DONE = "Ya está hecho"
    const val DISCARD = "Tirar"
    const val LATER_KINDS = "Los proyectos y los objetivos llegarán con la beta."
    const val PREVIOUS_DAY = "Día anterior"
    const val NEXT_DAY = "Día siguiente"
    const val BACK_TO_TODAY = "Volver a hoy"
    const val LAST_CHANCE = "último día"
    const val OPTIONS = "Más opciones"
    const val MARK_DONE = "Marcar como hecho"

    fun done(name: String) = "$name, hecho"
    fun postponed(name: String, day: LocalDate) = "$name, para el ${shortDate(day)}"
    fun skipped(name: String) = "$name, esta vez no"
    fun noted(name: String) = "$name, anotado"
    fun count(done: Int, total: Int) = "$done de $total"
    fun left(n: Int) = if (n == 1) "Queda 1" else "Quedan $n"
    fun times(done: Int, total: Int) = "$done de $total veces"
    fun happened(n: Int) = if (n == 1) "ha ocurrido 1 vez" else "ha ocurrido $n veces"
    fun doVariant(name: String) = "Hacer «$name»"
    fun minutes(n: Int) = "$n min"

    private val DAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    private val MONTHS = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre",
        "noviembre", "diciembre",
    )

    fun longDate(day: LocalDate) = "${DAYS[day.dayOfWeek.isoDayNumber - 1]}, ${shortDate(day)}"
    fun shortDate(day: LocalDate) = "${day.day} de ${MONTHS[day.month.number - 1]}"

    fun since(day: LocalDate, today: LocalDate): String = when (day.daysUntil(today)) {
        1 -> "desde ayer"
        in 2..6 -> "desde el ${DAYS[day.dayOfWeek.isoDayNumber - 1]}"
        else -> "desde el ${shortDate(day)}"
    }
}
