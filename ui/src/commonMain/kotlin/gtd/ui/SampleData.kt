// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Action
import gtd.core.Cadence
import gtd.core.DaySettings
import gtd.core.Direction
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Routine
import gtd.core.Since
import gtd.core.VariantRule
import gtd.core.Variants
import gtd.core.startOf
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Invented data to try the prototype on the first day, with a case of each kind. */
fun sampleData(today: LocalDate): AppData {
    val monday = startOf(Period.WEEK, today).minus(2, DateTimeUnit.WEEK)
    val yesterday = today.minus(1, DateTimeUnit.DAY)
    val daily = Cadence.Every(1, Period.DAY, monday)
    val workdays = Cadence.Weekdays(
        setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
    )
    var n = 0

    fun routine(
        name: String,
        importance: Importance,
        cadence: Cadence = daily,
        window: Period = Period.DAY,
        ifMissed: IfMissed = IfMissed.EXPIRES,
        minutes: Int? = null,
        direction: Direction = Direction.DO,
        variants: Variants? = null,
        from: LocalDate = monday,
    ) = Action(
        id = "sample-${++n}", name = name, created = from, importance = importance, minutes = minutes,
        variants = variants, routine = listOf(Since(from, Routine(cadence, window, ifMissed, direction))),
    )

    fun once(name: String, due: LocalDate? = null, minutes: Int? = null, importance: Importance = Importance.IMPORTANT) =
        Action("sample-${++n}", name, monday, importance, due = due, minutes = minutes)

    val actions = listOf(
        once("Renovar el abono de transporte", minutes = 20),
        routine("Meditar", Importance.ESSENTIAL, minutes = 15),
        routine(
            "Ejercicio de fuerza", Importance.ESSENTIAL, minutes = 40,
            variants = Variants(listOf("piernas", "brazos", "espalda"), VariantRule.InOrder),
        ),
        routine("Tomar la medicación", Importance.ESSENTIAL),
        once("Pagar el recibo del agua", due = yesterday, minutes = 5, importance = Importance.ESSENTIAL),
        routine("Leer", Importance.IMPORTANT, minutes = 30),
        routine("Estudiar", Importance.IMPORTANT, workdays, minutes = 45),
        routine(
            "Regar las plantas", Importance.IMPORTANT,
            Cadence.Every(3, Period.DAY, yesterday), ifMissed = IfMissed.WAITS, minutes = 10, from = yesterday,
        ),
        routine("Caligrafía", Importance.IMPROVEMENT, minutes = 10),
        routine("Estirar la espalda", Importance.IMPROVEMENT, minutes = 5),
        routine("Salir a correr", Importance.IMPORTANT, Cadence.Quota(2, Period.WEEK), Period.WEEK, minutes = 30),
        routine("Limpiar el baño", Importance.ESSENTIAL, Cadence.Quota(1, Period.WEEK), Period.WEEK, minutes = 30),
        routine("Revisar los gastos", Importance.IMPORTANT, Cadence.Quota(1, Period.MONTH), Period.MONTH, minutes = 20),
        routine("Bebidas azucaradas", Importance.IMPORTANT, direction = Direction.AVOID),
        once("Pedir cita en la peluquería", minutes = 5),
        once("Ordenar las fotos del viaje", minutes = 60, importance = Importance.IMPROVEMENT),
    )
    return AppData(
        actions = actions,
        captures = listOf(
            Capture("sample-c1", "Comprar un filtro para la cafetera"),
            Capture("sample-c2", "Aprender a hacer pan"),
        ),
        settings = DaySettings(taskOfTheDay = mapOf(today to actions.first().id)),
    )
}
