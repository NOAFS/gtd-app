// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Cadence
import gtd.core.Direction
import gtd.core.Horizon
import gtd.core.Occasion
import gtd.core.Period
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Result
import gtd.core.Stats
import gtd.core.at
import gtd.core.endOf
import gtd.core.log.Snapshot
import gtd.core.startOf
import kotlin.math.roundToInt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number

/** What was done in a week, a month or a year. It says what happened and leaves the opinion to the person. */
@Composable
fun StatsScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    val today = store.today
    var horizon by rememberSaveable { mutableStateOf(Horizon.WEEK) }
    var shown by rememberSaveable { mutableStateOf("$today") }
    val start = horizon.start(LocalDate.parse(shown))
    val end = horizon.end(start)
    val isCurrent = today in start..end
    val stats = remember(data, start, horizon, today) { Stats(data, start, end, today) }
    val before = remember(data, start, horizon, today) {
        val first = horizon.previous(start)
        Stats(data, first, horizon.end(first), today).times
    }

    Page(ui, t("Estadísticas", "Statistics")) {
        Choices(
            listOf(Horizon.WEEK to t("Semana", "Week"), Horizon.MONTH to t("Mes", "Month"), Horizon.YEAR to t("Año", "Year")),
            { it == horizon },
        ) {
            horizon = it
            shown = "$today"
        }
        Row(Modifier.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                periodName(horizon, start, today), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            IconButton(
                { shown = "${horizon.previous(start)}" }, Modifier.semantics { contentDescription = t("Periodo anterior", "Previous period") },
            ) { BackIcon() }
            IconButton(
                { shown = "${horizon.next(start)}" }, Modifier.semantics { contentDescription = t("Periodo siguiente", "Next period") },
                enabled = !isCurrent,
            ) { ForwardIcon() }
        }

        if (stats.times == 0 && stats.routines.isEmpty()) {
            Empty(t("No hay nada anotado en estos días", "Nothing was recorded in these days"))
            return@Page
        }
        NewBlock()
        Figure(
            t("Cosas hechas", "Things done"), "${stats.times}",
            when (horizon) {
                Horizon.WEEK -> t("La semana anterior completa: $before", "The whole week before: $before")
                Horizon.MONTH -> t("El mes anterior completo: $before", "The whole month before: $before")
                Horizon.YEAR -> t("El año anterior completo: $before", "The whole year before: $before")
            }.takeIf { before > 0 },
        )
        Figure(t("Tareas terminadas", "Tasks finished"), "${stats.finished}")
        if (stats.minutes > 0) {
            Figure(
                t("Tiempo, según tus estimaciones", "Time, according to your estimates"), duration(stats.minutes),
                t("Sin contar ${stats.withoutEstimate} sin estimar", "Not counting ${stats.withoutEstimate} without an estimate").takeIf { stats.withoutEstimate > 0 },
            )
        }
        val outcomes = store.plan(start, horizon).outcomes.values
        if (outcomes.isNotEmpty()) {
            val achieved = outcomes.count { it.achieved == true }
            Figure(t("Resultados conseguidos", "Outcomes achieved"), t("$achieved de ${outcomes.size}", "$achieved of ${outcomes.size}"))
        }

        if (stats.areas.any { it.area != null }) {
            GroupHeader(t("Por áreas", "By area"), null)
            val most = stats.areas.maxOf { it.times }
            for (one in stats.areas) {
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = t("Ver qué se ha hecho", "See what was done")) {
                        ui.nav.open(Route.AreaStats(one.area?.id, horizon, start))
                    }.padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Row {
                        Text(nameOfPlace(one.area), Modifier.weight(1f).padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            timesAndMinutes(one.times, one.minutes),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier.padding(top = 6.dp).fillMaxWidth(one.times.toFloat() / most).height(8.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
                    )
                }
            }
        }

        val (avoided, done) = stats.routines.partition { it.action.routine.at(end)?.direction == Direction.AVOID }
        for ((title, list) in listOf(t("Hábitos y rutinas", "Habits and routines") to done, t("Evitar: días superados", "Avoid: days overcome") to avoided)) {
            if (list.isEmpty()) continue
            GroupHeader(title, null)
            for (one in list) {
                // «Twice a week» is counted by weeks, not by times.
                val unit = (one.action.routine.at(end)?.cadence as? Cadence.Quota)?.let { " " + periods(it.per, one.total) }.orEmpty()
                ValueRow(one.action.name, t("${one.consistency.fulfilled} de ${one.total}", "${one.consistency.fulfilled} of ${one.total}") + unit) {
                    ui.nav.open(Route.History(one.action.id))
                }
            }
        }
        if (stats.routines.isNotEmpty()) {
            Hint(t("Lo que saltaste, aplazaste o tenías en pausa no cuenta en contra.", "What you skipped, postponed or had paused does not count against you."))
        }
    }
}

private fun periodName(horizon: Horizon, start: LocalDate, today: LocalDate) =
    (nameOf(horizon, start) + if (horizon == Horizon.MONTH && start.year != today.year) " ${start.year}" else "").replaceFirstChar { it.uppercase() }

private fun timesAndMinutes(times: Int, minutes: Int?) = listOfNotNull(timesOf(times), minutes?.takeIf { it > 0 }?.let(::duration)).joinToString(" · ")

/** Which actions add up to what the statistics say of an area. Touching one shows its days. */
@Composable
fun AreaStatsScreen(ui: Ui, route: Route.AreaStats) {
    val data = ui.store.data
    val today = ui.store.today
    val actions = remember(data, route, today) {
        Stats(data, route.start, route.horizon.end(route.start), today).actionsOf(route.id)
    }
    Page(ui, nameOfPlace(route.id?.let { data.areas[it] }), over = periodName(route.horizon, route.start, today)) {
        if (actions.isEmpty()) {
            Empty(t("No hay nada anotado en estos días", "Nothing was recorded in these days"))
            return@Page
        }
        NewBlock()
        Figure(t("Cosas hechas", "Things done"), "${actions.sumOf { it.times }}")
        val minutes = actions.sumOf { it.minutes ?: 0 }
        if (minutes > 0) Figure(t("Tiempo, según tus estimaciones", "Time, according to your estimates"), duration(minutes))
        GroupHeader(t("Qué has hecho", "What you did"), null)
        for (one in actions) {
            val value = timesAndMinutes(one.times, one.minutes)
            val action = one.action
            if (action != null) ValueRow(one.name, value) { ui.nav.open(Route.History(action.id)) }
            else Figure(one.name.ifEmpty { t("Acciones borradas", "Deleted actions") }, value)
        }
        if (minutes > 0 && actions.any { it.minutes == null }) {
            Hint(t("Lo que sale sin tiempo no tiene estimación.", "What has no time next to it has no estimate."))
        }
    }
}

private fun periods(period: Period, n: Int) = when (period) {
    Period.DAY -> if (n == 1) t("día", "day") else t("días", "days")
    Period.WEEK -> if (n == 1) t("semana", "week") else t("semanas", "weeks")
    Period.MONTH -> if (n == 1) t("mes", "month") else t("meses", "months")
}

private fun timesOf(n: Int) = if (n == 1) t("1 vez", "once") else t("$n veces", "$n times")

/** The figure goes below its name if they do not fit with large text. */
@Composable
private fun Figure(name: String, value: String, detail: String? = null) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).semantics(mergeDescendants = true) {},
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
    if (detail != null) Detail(detail)
}

/** A row of the history. Touching it goes to [day], to correct it. */
private class Line(val key: String, val day: LocalDate, val name: String, val value: String, val counts: Boolean)

private fun nameOf(o: Occasion): String = when {
    o.start == o.end -> longDate(o.start)
    o.start.day == 1 && o.end == endOf(Period.MONTH, o.start) -> nameOf(Horizon.MONTH, o.start)
    else -> nameOf(Horizon.WEEK, o.start)
}

/**
 * Every time something was done or left out, and when it was its turn and nothing was marked.
 * Touching a day goes to it, to correct it.
 */
@Composable
fun HistoryScreen(ui: Ui, id: String) {
    val store = ui.store
    val data = store.data
    val action = data.actions[id]
    LaunchedEffect(action == null) { if (action == null) ui.nav.back() }
    if (action == null) return
    val today = store.today
    val shown = remember(data, id) {
        data.records.of(id).filter { it.type == RecordType.DONE || it.type == RecordType.HAPPENED || it.type == RecordType.SKIPPED }
            .groupBy { it.day to it.type }.map { (_, same) -> same.last() to same.size }.sortedByDescending { it.first.day }
    }
    val counted = shown.filter { it.first.type != RecordType.SKIPPED }
    val missed = remember(data, id, today) { missedBy(data, id, today) }
    val overcome = remember(data, id, today) { overcomeLately(data, id, today) }
    val lines = shown.map { (record, times) -> Line(record.id, record.day, longDate(record.day), noteOf(record, times, action), record.type != RecordType.SKIPPED) } +
        missed.map { (o, done) ->
            val value = if (done == 0) t("sin marcar", "not marked") else t("$done de ${o.times} veces", "$done of ${o.times} times")
            Line("missed-${o.start}", o.end, nameOf(o), value, false)
        }

    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Historial", "History"))
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "name") { Text(action.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge) }
            if (lines.isEmpty() && overcome == null) {
                item(key = "empty") { Empty(t("Todavía no hay nada anotado", "Nothing has been recorded yet")) }
                return@LazyColumn
            }
            item(key = "totals") { InBlock(isFirst = true, isLast = true) { Totals(ui, action, counted, overcome) } }
            if (missed.isNotEmpty() || overcome != null && lines.isNotEmpty()) item(key = "help") { Hint(t("Toca un día para ir a él y corregirlo.", "Touch a day to go to it and correct it.")) }
            for ((month, inMonth) in lines.sortedByDescending { it.day }.groupBy { startOf(Period.MONTH, it.day) }) {
                item(key = "$month") {
                    val name = monthName(month.month.number).replaceFirstChar { it.uppercase() }
                    GroupHeader(if (month.year == today.year) name else "$name ${month.year}", "${inMonth.count { it.counts }}")
                }
                items(inMonth.size, key = { inMonth[it].key }) { i ->
                    val line = inMonth[i]
                    InBlock(i == 0, i == inMonth.lastIndex) {
                        ValueRow(line.name.replaceFirstChar { it.uppercase() }, line.value) { ui.goTo(line.day) }
                    }
                }
            }
        }
    }
}

/**
 * The occasions of a routine that came and went without being fulfilled, with the days it was done
 * in each. Of something to avoid, what happened is already in the history.
 */
private fun missedBy(data: Snapshot, id: String, today: LocalDate): List<Pair<Occasion, Int>> {
    val action = data.actionsInPlace.firstOrNull { it.id == id && it.isRoutine } ?: return emptyList()
    if (action.routine.at(today)?.direction == Direction.AVOID) return emptyList()
    val done = data.records.doneDays(id)
    return data.agenda.results(action, action.routine.keys.min(), today, today)
        .filter { it.second == Result.MISSED }.map { (o, _) -> o to done[o.start].orEmpty().size }
}

/** How something to avoid has gone in the last [LATELY] days, not counting today, which has not ended. Null for the rest. */
private fun overcomeLately(data: Snapshot, id: String, today: LocalDate): String? {
    val action = data.actionsInPlace.firstOrNull { it.id == id && it.isRoutine } ?: return null
    if (action.routine.at(today)?.direction != Direction.AVOID) return null
    val results = data.agenda.results(action, today.minus(LATELY, DateTimeUnit.DAY), today, today)
    if (results.isEmpty()) return null
    val good = results.count { it.second == Result.FULFILLED }
    // Something that goes by weeks or months is not counted by days.
    return if (results.all { (o, _) -> o.start == o.end }) t("$good de ${results.size} días", "$good of ${results.size} days") else t("$good de ${results.size} veces", "$good of ${results.size} times")
}

private const val LATELY = 30
private const val MEASURED_DAYS = 28

@Composable
private fun Totals(ui: Ui, action: Action, counted: List<Pair<Record, Int>>, overcome: String?) = Column {
    if (overcome != null) Figure(t("Superado en los últimos $LATELY días", "Overcome in the last $LATELY days"), overcome)
    val isAvoid = action.routine.at(ui.store.today)?.direction == Direction.AVOID
    val store = ui.store
    val inYear = counted.filter { it.first.day.year == store.today.year }
    fun sum(list: List<Pair<Record, Int>>) = timesOf(list.sumOf { if (it.first.type == RecordType.HAPPENED) it.second else 1 }) +
        list.sumOf { it.first.quantity ?: 0.0 }.takeIf { it > 0 }?.let { " · " + amount(it, action.unit) }.orEmpty()
    // Next to the days that were overcome, a plain total could be taken for more of them.
    if (!isAvoid) Figure(t("En total", "In all"), sum(counted)) else if (counted.isNotEmpty()) Figure(t("Ocurrió, en total", "It happened, in all"), sum(counted))
    if (inYear.size < counted.size) Figure(if (isAvoid) t("Ocurrió este año", "It happened this year") else t("Este año", "This year"), sum(inYear))
    val lately = counted.map { it.first }.filter { it.day > store.today.minus(MEASURED_DAYS, DateTimeUnit.DAY) }
    for ((key, measure) in action.measuresAsked) {
        val values = lately.mapNotNull { it.measures[key] }
        if (values.isNotEmpty()) Figure(t("${measure.title}, media de $MEASURED_DAYS días", "${measure.title}, average of $MEASURED_DAYS days"), number((values.average() * 10).roundToInt() / 10.0))
    }
    if (action.isRoutine) {
        val c = remember(store.data, store.today) {
            store.data.agenda.consistency(store.data.actionsInPlace.first { it.id == action.id }, store.today.minus(1, DateTimeUnit.YEAR), store.today, store.today)
        }
        if (c.fulfilled + c.missed > 0) {
            val total = c.fulfilled + c.missed
            Figure(
                if (isAvoid) t("Superado en 12 meses", "Overcome in 12 months") else t("Cumplido en 12 meses", "Fulfilled in 12 months"),
                t("${c.fulfilled} de $total", "${c.fulfilled} of $total"),
            )
        }
    }
}

private fun noteOf(record: Record, times: Int, action: Action): String = when (record.type) {
    RecordType.SKIPPED -> t("no tocaba", "left out")
    RecordType.HAPPENED -> if (times == 1) t("ocurrió", "it happened") else t("ocurrió $times veces", "it happened $times times")
    else -> listOfNotNull(record.variant, record.quantity?.let { amount(it, action.unit) }, noted(action, record.measures, record.note)).joinToString(" · ").ifEmpty { t("hecho", "done") }
}
