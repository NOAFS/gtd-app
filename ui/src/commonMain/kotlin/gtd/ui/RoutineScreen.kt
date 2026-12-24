// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Cadence
import gtd.core.Direction
import gtd.core.IfMissed
import gtd.core.Period
import gtd.core.Review
import gtd.core.Routine
import gtd.core.VariantRule
import gtd.core.Variants
import gtd.core.at
import gtd.core.occasions
import gtd.core.routineFor
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

private enum class Shape { ONCE, WEEKDAYS, EVERY, AFTER, SPACED, QUOTA }

/** Days between one review and the next, for whoever does not want to think about it. */
private val USUAL_WAITS = listOf(1, 2, 3, 7, 14, 30, 60)

private const val LONGEST_WAIT = 3650

/** Whether it is reviewed after waits that grow. */
internal fun Action.isSpaced(day: LocalDate) = (routineFor(day)?.cadence as? Cadence.AfterLast)?.isSpaced == true

private enum class Turn { ORDER, WEEKS, HAND }

/** What is being chosen, before it is saved. It can hold anything the person taps on the way. */
private data class Draft(
    val shape: Shape,
    val days: Set<DayOfWeek>,
    val n: Int,
    val unit: Period,
    /** The days between reviews, from the shortest wait to the longest. */
    val waits: List<Int>,
    val times: Int,
    val per: Period,
    val start: LocalDate,
    val window: Period,
    val expires: Boolean,
    val avoid: Boolean,
    val variants: List<String>,
    val turn: Turn,
    val weeks: Int,
    /** What the weeks of the last variant are counted from, if that was already decided. */
    val countedFrom: LocalDate?,
) {
    /** Only these can be done on any day of a wider window. */
    val canBeWide: Boolean
        get() = !avoid && when (shape) {
            Shape.WEEKDAYS -> days.size == 1
            Shape.EVERY, Shape.AFTER -> unit != Period.DAY || n >= 7
            else -> false
        }

    fun routine(): Routine? {
        val cadence = when (shape) {
            Shape.ONCE -> return null
            Shape.WEEKDAYS -> Cadence.Weekdays(days)
            Shape.EVERY -> Cadence.Every(n, unit, start)
            Shape.AFTER -> Cadence.AfterLast(n, unit, start)
            Shape.SPACED -> Cadence.AfterLast(waits.last(), Period.DAY, start, waits.dropLast(1))
            Shape.QUOTA -> Cadence.Quota(times, per)
        }
        return Routine(
            cadence,
            window = if (shape == Shape.QUOTA) per else if (canBeWide) window else Period.DAY,
            ifMissed = if (shape != Shape.AFTER && shape != Shape.SPACED && (expires || avoid)) IfMissed.EXPIRES else IfMissed.WAITS,
            direction = if (avoid) Direction.AVOID else Direction.DO,
        )
    }

    fun variants(): Variants? = variants.ifEmpty { null }?.let {
        Variants(
            it,
            when (turn) {
                Turn.ORDER -> VariantRule.InOrder
                Turn.WEEKS -> VariantRule.EveryWeeks(weeks, countedFrom ?: start)
                Turn.HAND -> VariantRule.ByHand
            },
        )
    }
}

private fun draftOf(action: Action, today: LocalDate): Draft {
    val routine = action.routine.at(today) ?: action.routine.values.lastOrNull()
    val cadence = routine?.cadence
    val rule = action.variants?.rule
    return Draft(
        shape = when (cadence) {
            null -> Shape.EVERY
            is Cadence.Weekdays -> Shape.WEEKDAYS
            is Cadence.Every -> Shape.EVERY
            is Cadence.AfterLast -> if (cadence.isSpaced) Shape.SPACED else Shape.AFTER
            is Cadence.Quota -> Shape.QUOTA
        },
        days = (cadence as? Cadence.Weekdays)?.days ?: setOf(today.dayOfWeek),
        n = (cadence as? Cadence.Every)?.n ?: (cadence as? Cadence.AfterLast)?.n ?: 1,
        unit = (cadence as? Cadence.Every)?.unit ?: (cadence as? Cadence.AfterLast)?.unit ?: Period.DAY,
        waits = (cadence as? Cadence.AfterLast)?.takeIf { it.isSpaced }?.let { it.before + it.n } ?: USUAL_WAITS,
        times = (cadence as? Cadence.Quota)?.times ?: 2,
        per = (cadence as? Cadence.Quota)?.per ?: Period.WEEK,
        start = (cadence as? Cadence.Every)?.anchor ?: (cadence as? Cadence.AfterLast)?.first ?: action.due ?: today,
        window = routine?.window ?: Period.DAY,
        expires = routine?.ifMissed == IfMissed.EXPIRES,
        avoid = routine?.direction == Direction.AVOID,
        variants = action.variants?.names.orEmpty(),
        turn = when (rule) {
            is VariantRule.EveryWeeks -> Turn.WEEKS
            VariantRule.ByHand -> Turn.HAND
            else -> Turn.ORDER
        },
        weeks = (rule as? VariantRule.EveryWeeks)?.weeks ?: 6,
        countedFrom = (rule as? VariantRule.EveryWeeks)?.anchor,
    )
}

/** Chooses when something repeats. What was done before keeps the rule it had then. */
@Composable
fun RoutineScreen(ui: Ui, id: String) {
    val store = ui.store
    val action = store.data.actions[id]
    LaunchedEffect(action == null) { if (action == null) ui.nav.back() }
    if (action == null) return
    val today = store.today
    var d by remember { mutableStateOf(draftOf(action, today)) }
    var isPickingDate by remember { mutableStateOf(false) }
    val result = remember(d) {
        val routine = d.routine()
        // Whatever was going to hold later is replaced too.
        val timeline = if (routine == null) emptyMap() else action.routine.filterKeys { it < today } + (today to routine)
        action.copy(routine = timeline, variants = if (routine == null || d.avoid) null else d.variants(), due = action.due.takeIf { routine == null })
    }

    Page(ui, action.name, over = t("Repetición", "Repeats")) {
        Choices(
            listOf(
                Shape.ONCE to t("Una sola vez", "Only once"),
                Shape.WEEKDAYS to t("Días de la semana", "Days of the week"),
                Shape.EVERY to t("Cada cierto tiempo", "Every so often"),
                Shape.AFTER to t("Después de la última vez", "After the last time"),
                Shape.SPACED to t("Repasos, cada vez más separados", "Reviews, further and further apart"),
                Shape.QUOTA to t("Varias veces por semana o mes", "Several times a week or month"),
            ),
            { it == d.shape }, {
                // Reviews count what was done since they start, so what was done for another reason stays out.
                val start = if (it == Shape.SPACED && !action.isSpaced(today)) today else d.start
                d = d.copy(shape = it, start = start, avoid = d.avoid && (it == Shape.EVERY || it == Shape.WEEKDAYS))
            },
        )

        when (d.shape) {
            Shape.ONCE -> Unit
            Shape.WEEKDAYS -> {
                GroupHeader(t("Qué días", "Which days"), null)
                Choices(DayOfWeek.entries.map { it to dayName(it.isoDayNumber).take(3) }, { it in d.days }) {
                    val days = if (it in d.days) d.days - it else d.days + it
                    if (days.isNotEmpty()) d = d.copy(days = days)
                }
            }
            Shape.EVERY, Shape.AFTER -> {
                NewBlock()
                Stepper(if (d.shape == Shape.EVERY) t("Cada", "Every") else t("Pasados", "After"), d.n, 1..60) { d = d.copy(n = it) }
                Choices(
                    listOf(
                        Period.DAY to (if (d.n == 1) t("día", "day") else t("días", "days")),
                        Period.WEEK to (if (d.n == 1) t("semana", "week") else t("semanas", "weeks")),
                        Period.MONTH to (if (d.n == 1) t("mes", "month") else t("meses", "months")),
                    ),
                    { it == d.unit }, { d = d.copy(unit = it) },
                )
                ValueRow(t("Empieza", "Starts"), relativeDate(d.start, today)) { isPickingDate = true }
            }
            Shape.SPACED -> {
                GroupHeader(t("Días entre un repaso y el siguiente", "Days between one review and the next"), null)
                WaitsEditor(d.waits) { d = d.copy(waits = it) }
                Hint(
                    if (d.waits.last() == 1) t("Vuelve al día siguiente de hacerlo.", "It comes back the day after you do it.")
                    else t(
                        "Cada vez que lo haces, tarda un poco más en volver. Al llegar al final sigue cada ${d.waits.last()} días.",
                        "Each time you do it, it takes a little longer to come back. At the end it goes on every ${d.waits.last()} days.",
                    ),
                )
                ValueRow(t("Empieza", "Starts"), relativeDate(d.start, today)) { isPickingDate = true }
            }
            Shape.QUOTA -> {
                NewBlock()
                Stepper(t("Veces", "Times"), d.times, 1..(if (d.per == Period.WEEK) 7 else 28)) { d = d.copy(times = it) }
                Choices(
                    listOf(Period.WEEK to t("por semana", "a week"), Period.MONTH to t("al mes", "a month")),
                    { it == d.per }, { d = d.copy(per = it, times = if (it == Period.WEEK) minOf(d.times, 7) else d.times) },
                )
            }
        }

        if (d.canBeWide) {
            GroupHeader(t("Cuándo se puede hacer", "When it can be done"), null)
            Choices(
                listOf(
                    Period.DAY to t("Ese día", "That day"),
                    Period.WEEK to t("Cualquier día de esa semana", "Any day of that week"),
                    Period.MONTH to t("Cualquier día de ese mes", "Any day of that month"),
                ).filter { it.first != Period.MONTH || d.unit == Period.MONTH },
                { it == d.window }, { d = d.copy(window = it) },
            )
        }

        if (d.shape != Shape.ONCE && d.shape != Shape.AFTER && d.shape != Shape.SPACED && !d.avoid) {
            GroupHeader(t("Si no se hace", "If it is not done"), null)
            Choices(
                listOf(true to t("Caduca", "Expires"), false to t("Sigue pendiente", "Stays pending")),
                { it == d.expires }, { d = d.copy(expires = it) },
            )
            Hint(
                if (d.expires) t(
                    "Es un hábito: si pasa el momento, se deja pasar. Si el lunes no meditas, el martes no te lo reclama y el lunes queda sin hacer.",
                    "It is a habit: when the moment is gone, it is gone. If you do not meditate on Monday, Tuesday does not ask you for it, and Monday stays undone.",
                )
                else t(
                    "Es una tarea que vuelve: sigue pendiente hasta hacerla, y nunca se acumulan dos. Si el lunes no sacas la basura, el martes sigue en Hoy.",
                    "It is a task that comes back: it stays until done, and two never pile up. If you do not take the rubbish out on Monday, it is still in Today on Tuesday.",
                ),
            )
        }
        if (d.shape == Shape.EVERY || d.shape == Shape.WEEKDAYS) {
            NewBlock()
            SwitchRow(
                t("Es algo que quiero evitar", "It is something I want to avoid"),
                t("Se toca solo si ocurre. Si no, el día cuenta como superado.", "Touch it only if it happens. Otherwise the day counts as overcome."),
                d.avoid,
            ) { d = d.copy(avoid = it) }
        }

        if (d.shape != Shape.ONCE && !d.avoid) VariantsEditor(d) { d = it }

        if (d.shape != Shape.ONCE) {
            val next = remember(result, store.data) {
                if (d.shape == Shape.SPACED) nextReviews(Agenda(listOf(result), store.data.records), result, today) else nextDays(result, today)
            }
            GroupHeader(t("Próximas", "Coming"), null)
            if (d.shape == Shape.SPACED) Hint(t("Si haces cada repaso el día que toca:", "If you do each review on its day:"))
            Hint(next.ifEmpty { t("Según cuándo se haga", "Depending on when it is done") })
            val busy = remember(result, store.data) { fullDays(store.review, result, today) }
            if (busy.isNotEmpty()) {
                Text(
                    busy.joinToString("\n"),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (action.isRoutine && result.isRoutine) {
            Hint(t("Vale desde hoy. Lo anterior se queda como estaba.", "It holds from today. What came before stays as it was."))
        }
        MainButton(t("Guardar", "Save")) {
            ui.offerUndo(t("Repetición guardada", "Repetition saved"), store.save(result))
            ui.nav.back()
        }
    }
    if (isPickingDate) DateDialog(d.start, onClose = { isPickingDate = false }) { d = d.copy(start = it) }
}

/** The waits as chips, always from the shortest to the longest. */
@Composable
private fun WaitsEditor(waits: List<Int>, onChange: (List<Int>) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (n in waits) InputChip(
            false, { onChange(waits - n) }, { Text("$n") },
            Modifier.semantics { contentDescription = t("Quitar la espera de $n días", "Remove the wait of $n days") },
            enabled = waits.size > 1, trailingIcon = { CloseIcon() },
        )
    }
    AddField(t("Añadir otra espera, en días", "Add another wait, in days"), isNumber = true) { text ->
        text.toIntOrNull()?.takeIf { it in 1..LONGEST_WAIT }?.let { onChange((waits + it).distinct().sorted()) }
    }
}

@Composable
private fun VariantsEditor(d: Draft, onChange: (Draft) -> Unit) {
    GroupHeader(t("Variantes", "Variants"), null)
    if (d.variants.isEmpty()) {
        Hint(
            t(
                "Para rutinas que cambian, como entrenar piernas, brazos y espalda, o descansar una semana de cada seis.",
                "For routines that change, such as training legs, arms and back, or resting one week in six.",
            ),
        )
    }
    for (name in d.variants) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f).padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyLarge)
            IconButton(
                { onChange(d.copy(variants = d.variants - name)) },
                Modifier.padding(end = 8.dp).semantics { contentDescription = t("Quitar $name", "Remove $name") },
            ) { CloseIcon() }
        }
    }
    AddField(t("Añadir una variante", "Add a variant")) { if (it !in d.variants) onChange(d.copy(variants = d.variants + it)) }
    if (d.variants.size > 1) {
        Choices(
            listOf(
                Turn.ORDER to t("Por orden", "In order"),
                Turn.WEEKS to t("La última, de vez en cuando", "The last one, now and then"),
                Turn.HAND to t("La elijo yo", "I choose"),
            ),
            { it == d.turn }, { onChange(d.copy(turn = it)) },
        )
        if (d.turn == Turn.WEEKS) {
            Stepper(t("Una semana de cada", "One week in every"), d.weeks, 2..52) { onChange(d.copy(weeks = it)) }
            val last = d.variants.last()
            Hint(
                if (d.variants.size == 2) t("Esa semana toca «$last».", "That week it is “$last”.")
                else t("Esa semana toca «$last». Las demás semanas, las otras van por orden.", "That week it is “$last”. The other weeks, the rest go in order."),
            )
        }
    }
}

@Composable
fun Stepper(name: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Row(
    Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    IconButton(
        { onChange(value - 1) },
        Modifier.semantics { contentDescription = t("$name: menos", "$name: fewer") },
        enabled = value > range.first,
    ) { MinusIcon() }
    Text("$value", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium)
    IconButton(
        { onChange(value + 1) },
        Modifier.semantics { contentDescription = t("$name: más", "$name: more") },
        enabled = value < range.last,
    ) { PlusIcon() }
}

private fun nextReviews(agenda: Agenda, action: Action, today: LocalDate): String =
    agenda.comingIfDone(action, today, 6).joinToString(", ") { relativeDate(it, today) }

private fun nextDays(action: Action, today: LocalDate): String =
    action.occasions(today, today.plus(400, DateTimeUnit.DAY)).take(4).joinToString(", ") {
        if (it.start == it.end) relativeDate(it.start, today)
        else t("del ${shortDate(it.start)} al ${shortDate(it.end)}", "${shortDate(it.start)} to ${shortDate(it.end)}")
    }

/**
 * The days that would go over the time there is: those of a week in a routine, and its date in a
 * one-off action. If [isNew], only those that it makes worse than they already are.
 */
internal fun fullDays(review: Review, action: Action, today: LocalDate, isNew: Boolean = true): List<String> {
    val days = if (action.isRoutine) (0..6).map { today.plus(it, DateTimeUnit.DAY) } else listOfNotNull(action.due?.takeIf { it >= today })
    return days.mapNotNull { day ->
        val load = review.load(day, action)
        val before = (if (isNew) review.load(day) else review.load(day, action.copy(minutes = null))).minutes
        if (!load.isTooMuch || load.minutes <= before) return@mapNotNull null
        val name = if (action.isRoutine) dayName(day.dayOfWeek.isoDayNumber) else longDate(day)
        t(
            "Con esta, el $name suma ${duration(load.minutes)}. Tu límite es ${duration(load.limit!!)}.",
            "With this one, $name adds up to ${duration(load.minutes)}. Your limit is ${duration(load.limit!!)}.",
        )
    }
}
