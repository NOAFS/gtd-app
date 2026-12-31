// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Period
import gtd.core.endOf
import gtd.core.log.Snapshot
import gtd.core.startOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.coroutines.CoroutineContext

/** How many days the list goes on after the weeks that are drawn. */
private const val DAYS_AFTER = 14

/** With less room than this, the whole month would leave none for the list. */
private val ROOM_FOR_MONTH = 480.dp

/** One line of a day: something of the person, or an appointment, which only its own calendar can change. */
internal class Entry(val id: String, val name: String, val note: String?, val time: LocalTime?, val action: Action?)

/** What the calendar showed last, to show it at once on coming back, while it is looked at again. */
internal class CalendarSeen {
    /** The days that [tasks] are of, or null until they are known. */
    var reach by mutableStateOf<ClosedRange<LocalDate>?>(null)
    var tasks by mutableStateOf(emptyMap<LocalDate, List<Entry>>())
    var appointments by mutableStateOf(emptyMap<LocalDate, List<Entry>>())
}

/** Where what takes long is worked out, so that the screen does not wait. */
internal var background: CoroutineContext = Dispatchers.Default

/** The first and the last day that are looked at with the month of [day]: its whole weeks and some more for the list. */
private fun reachOf(day: LocalDate): ClosedRange<LocalDate> =
    startOf(Period.WEEK, startOf(Period.MONTH, day))..endOf(Period.WEEK, endOf(Period.MONTH, day)).plus(DAYS_AFTER, DateTimeUnit.DAY)

private fun Snapshot.entriesIn(reach: ClosedRange<LocalDate>, today: LocalDate): Map<LocalDate, List<Entry>> {
    val all = LinkedHashMap<LocalDate, MutableList<Entry>>()
    fun noteOf(action: Action, first: String?) = listOfNotNull(first, action.place?.let(::place)?.name).joinToString(" · ").ifEmpty { null }
    for ((day, list) in agenda.upcoming(today, reach.start, reach.endInclusive)) {
        list.mapTo(all.getOrPut(day) { ArrayList() }) { p ->
            Entry(p.action.id, titleOf(p.action, p.variant), noteOf(p.action, noteOf(p, day)), p.action.time, p.action)
        }
    }
    for ((day, list) in agenda.doneIn(reach.start, minOf(reach.endInclusive, today))) {
        list.mapTo(all.getOrPut(day) { ArrayList() }) { (action, variant) ->
            Entry("done-${action.id}", titleOf(action, variant), noteOf(action, t("hecha", "done")), null, action)
        }
    }
    return all
}

private fun entryOf(appointment: Appointment, number: Int): Entry {
    val (from, to) = appointment.from to appointment.to
    val hours = when {
        from != null && to != null && to != from -> "${shortTime(from)} – ${shortTime(to)}"
        from != null -> shortTime(from)
        to != null -> t("hasta las ", "until ") + shortTime(to)
        else -> t("todo el día", "all day")
    }
    return Entry("appointment-$number", appointment.name, listOf(hours, appointment.calendar).filter { it.isNotEmpty() }.joinToString(" · "), from, null)
}

/** The appointments of the whole day first, then all that has a time, and at the end what can be done at any. */
private fun together(tasks: List<Entry>, appointments: List<Entry>): List<Entry> {
    val (timed, wholeDay) = appointments.partition { it.time != null }
    val (atTime, whenever) = tasks.partition { it.time != null }
    return wholeDay + (timed + atTime).sortedBy { it.time } + whenever
}

/** What the calendar has with the day that is chosen, already without what is hidden. */
private class Shown(
    val day: LocalDate, val reach: ClosedRange<LocalDate>, val isKnown: Boolean, val hasTasks: Boolean, val hasAppointments: Boolean,
    private val tasks: Map<LocalDate, List<Entry>>, private val appointments: Map<LocalDate, List<Entry>>, val later: List<Action>,
) {
    fun count(date: LocalDate) = tasks[date].orEmpty().size to appointments[date].orEmpty().size
    fun entries(date: LocalDate) = together(tasks[date].orEmpty(), appointments[date].orEmpty())
}

@Composable
private fun shownIn(ui: Ui): Shown {
    val store = ui.store
    val data = store.data
    val day = ui.nav.calendarDay ?: store.today
    val reach = remember(day.year, day.month) { reachOf(day) }
    val seen = ui.calendarSeen
    // Without appointments there is nothing to tell them apart from, nor a button to bring them back.
    val hasTasks = ui.platform.calendar == null || store.showsTasksInCalendar
    val hasAppointments = ui.platform.calendar != null && store.showsAppointmentsInCalendar
    val later = remember(data, reach) {
        data.actionsInPlace.filter { a -> !a.isRoutine && a.due.let { it != null && it > maxOf(store.today, reach.endInclusive) } && Agenda.isOpen(a, data.records) }.sortedBy { it.due }
    }
    return Shown(
        day, reach, seen.reach == reach, hasTasks, hasAppointments,
        if (hasTasks) seen.tasks else emptyMap(), if (hasAppointments) seen.appointments else emptyMap(), later,
    )
}

/** The month above, and below what there is from the chosen day on. To look at: things are done from Today. */
@Composable
fun CalendarScreen(ui: Ui) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val store = ui.store
    val data = store.data
    val today = store.today
    val shown = shownIn(ui)
    val day = shown.day
    val reach = shown.reach
    val seen = ui.calendarSeen
    LaunchedEffect(data, today, reach) {
        val found = withContext(background) { data.entriesIn(reach, today) }
        seen.tasks = found
        seen.reach = reach
    }
    val calendar = ui.platform.calendar
    if (calendar != null && shown.hasAppointments) {
        // They can change in another app, so they are read again while they are on screen.
        WhileVisible(reach to store.hiddenCalendars) {
            store.meetCalendars(calendar::calendars)
            while (true) {
                seen.appointments = calendar.appointments(reach.start, reach.endInclusive, store.hiddenCalendars).mapValues { (_, list) -> list.mapIndexed { i, it -> entryOf(it, i) } }
                delay(60_000)
            }
        }
    }

    // With the days at its right, the month takes all the height.
    val isAlone = LocalLayout.current == Layout.TWO
    val hasRoom = maxHeight >= ROOM_FOR_MONTH
    var wantsWeek by rememberSaveable { mutableStateOf(false) }
    val isWeek = !isAlone && (wantsWeek || !hasRoom)
    val list = rememberSaveable(day, saver = LazyListState.Saver) { LazyListState() }
    // Going down the list leaves only the week, and pulling when there is nothing above brings the month back.
    val folding = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0 || wantsWeek) return Offset.Zero
                wantsWeek = true
                return available
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && consumed.y == 0f && source == NestedScrollSource.UserInput) wantsWeek = false
                return Offset.Zero
            }
        }
    }
    fun move(by: Int) {
        val first = startOf(Period.MONTH, day)
        ui.nav.showInCalendar(
            if (isWeek) day.plus(7 * by, DateTimeUnit.DAY)
            else first.plus(by, DateTimeUnit.MONTH).let { if (it == startOf(Period.MONTH, today)) today else it },
        )
    }

    fun choose(date: LocalDate) {
        ui.nav.showInCalendar(date)
        // What is open at the right would hide the day.
        if (isAlone && ui.nav.detail != null) ui.nav.closeDetail()
    }

    Column(Modifier.fillMaxSize().nestedScroll(folding)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            MenuButton(ui)
            Text(
                monthName(day.month.number).replaceFirstChar { it.uppercase() } + if (day.year == today.year) "" else " ${day.year}",
                Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            if (day != today) QuietButton(nameOf(Tab.TODAY)) { ui.nav.showInCalendar(null) }
            IconButton({ move(-1) }, Modifier.semantics { contentDescription = if (isWeek) t("Semana anterior", "Previous week") else t("Mes anterior", "Previous month") }) { BackIcon() }
            IconButton({ move(1) }, Modifier.semantics { contentDescription = if (isWeek) t("Semana siguiente", "Next week") else t("Mes siguiente", "Next month") }) { ForwardIcon() }
        }
        if (calendar != null) Filters(ui, calendar)
        if (isAlone) {
            BoxWithConstraints(Modifier.weight(1f).padding(bottom = 12.dp)) { Weeks(shown, today, isWeek = false, { move(it) }, maxHeight, ::choose) }
            return@Column
        }
        Weeks(shown, today, isWeek, { move(it) }, onChoose = ::choose)
        if (hasRoom) {
            Box(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { wantsWeek = !wantsWeek }.height(32.dp)
                    .semantics { contentDescription = if (isWeek) t("Ver el mes entero", "Show the whole month") else t("Ver solo la semana", "Show only the week") },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, PaddingValues(bottom = 96.dp)) { days(ui, shown, today) }
    }
}

/** In a wide window, what there is from the chosen day on, at the right of the month. */
@Composable
internal fun CalendarDays(ui: Ui) {
    val shown = shownIn(ui)
    val list = rememberSaveable(shown.day, saver = LazyListState.Saver) { LazyListState() }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 12.dp, bottom = 32.dp)) { days(ui, shown, ui.store.today) }
}

private fun LazyListScope.days(ui: Ui, shown: Shown, today: LocalDate) {
    for (date in generateSequence(shown.day) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= shown.reach.endInclusive }) {
        val entries = shown.entries(date)
        if (entries.isEmpty() && date != shown.day) continue
        item(key = "$date") { DayHeader(date, today) { ui.goTo(date) } }
        if (entries.isEmpty() && shown.isKnown) item(key = "$date-empty") {
            Hint(
                when {
                    shown.hasTasks -> t("Nada con fecha este día.", "Nothing with a date on this day.")
                    shown.hasAppointments -> t("Ninguna cita este día.", "No appointments on this day.")
                    else -> t("Las tareas y las citas están ocultas.", "The tasks and the appointments are hidden.")
                },
            )
        }
        items(entries.size, key = { "$date-${entries[it].id}" }) { i ->
            val entry = entries[i]
            InBlock(i == 0, i == entries.lastIndex) {
                EntryRow(entry) { if (entry.action != null) ui.nav.open(Route.EditAction(entry.action.id)) else ui.platform.calendar?.open(date) }
            }
        }
    }
    if (shown.hasTasks && shown.later.isNotEmpty()) {
        item(key = "later") { GroupHeader(t("Más adelante", "Later"), "${shown.later.size}") }
        items(shown.later.size, key = { "later-${shown.later[it].id}" }) { i ->
            InBlock(i == 0, i == shown.later.lastIndex) { ValueRow(shown.later[i].name, relativeDate(shown.later[i].due!!, today)) { ui.nav.open(Route.EditAction(shown.later[i].id)) } }
        }
    }
    if (shown.hasTasks) item(key = "help") {
        Hint(
            t("Sin contar lo que haces casi a diario. Toca el nombre de un día para verlo entero.", "Leaving out what you do nearly every day. Touch the name of a day to see all of it."),
            Modifier.padding(top = 16.dp),
        )
    }
}

/** Whether the tasks and the appointments are here, each with its mark, and the appointments of which calendars. */
@Composable
private fun Filters(ui: Ui, calendar: PhoneCalendar) {
    val store = ui.store
    var isChoosing by remember { mutableStateOf(false) }
    val turnOn = calendar.rememberPermission { isAllowed ->
        if (!isAllowed) ui.say(calendar.whenNotAllowed)
        else ui.launch {
            store.hideAsOthers(calendar.calendars())
            store.showAppointmentsInCalendar(true)
        }
    }
    val isOn = store.showsAppointmentsInCalendar
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val hasTasks = store.showsTasksInCalendar
        FilterChip(hasTasks, { store.showTasksInCalendar(!hasTasks) }, { Text(t("Tareas", "Tasks")) }, leadingIcon = { Mark(isTask = true, 8.dp) })
        FilterChip(isOn, { if (isOn) store.showAppointmentsInCalendar(false) else turnOn() }, { Text(t("Citas", "Appointments")) }, leadingIcon = { Mark(isTask = false, 8.dp) })
        if (isOn) FilterChip(false, { isChoosing = true }, { Text(t("Calendarios", "Calendars")) })
    }
    if (isChoosing) CalendarsDialog(ui, calendar) { isChoosing = false }
}

/** The weeks of the month of the day that is chosen, or only its own. With a [height] to fill, the days also say what they have. */
@Composable
private fun Weeks(shown: Shown, today: LocalDate, isWeek: Boolean, onMove: (Int) -> Unit, height: Dp? = null, onChoose: (LocalDate) -> Unit) {
    val day = shown.day
    val first = startOf(Period.WEEK, if (isWeek) day else startOf(Period.MONTH, day))
    val last = endOf(Period.WEEK, if (isWeek) day else endOf(Period.MONTH, day))
    val move by rememberUpdatedState(onMove)
    val swipe = Modifier.pointerInput(Unit) {
        var way = 0f
        detectHorizontalDragGestures(onDragStart = { way = 0f }, onDragEnd = { if (way > 48.dp.toPx()) move(-1) else if (way < -48.dp.toPx()) move(1) }) { _, by -> way += by }
    }
    Column(Modifier.fillMaxWidth().then(swipe).padding(horizontal = 12.dp)) {
        Row(Modifier.clearAndSetSemantics {}) {
            for (n in 1..7) {
                Text(
                    if (Language.isSpanish) "LMXJVSD"[n - 1].toString() else "MTWTFSS"[n - 1].toString(),
                    Modifier.weight(1f).padding(vertical = 4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val mondays = generateSequence(first) { it.plus(7, DateTimeUnit.DAY) }.takeWhile { it <= last }.toList()
        val line = with(LocalDensity.current) { 16.sp.toDp() }
        // What is left of the height, without the letters of the days, for each week.
        val tall = height?.let { ((it - line * 2) / mondays.size).coerceIn(48.dp, 150.dp) }
        val names = tall?.let { ((it - 52.dp) / line).toInt().coerceAtLeast(0) } ?: 0
        for (monday in mondays) {
            Row(if (tall == null) Modifier else Modifier.height(tall)) {
                for (n in 0..6) {
                    val date = monday.plus(n, DateTimeUnit.DAY)
                    DayCell(date, date == day, date == today, isWeek || date.month == day.month, shown.count(date), Modifier.weight(1f), if (names > 0) shown.entries(date) else emptyList(), names) { onChoose(date) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, isChosen: Boolean, isToday: Boolean, isInside: Boolean, count: Pair<Int, Int>, modifier: Modifier, entries: List<Entry>, names: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (tasks, appointments) = count
    val name = listOfNotNull(
        longDate(date), t("hoy", "today").takeIf { isToday },
        (if (tasks == 1) t("1 tarea", "1 task") else t("$tasks tareas", "$tasks tasks")).takeIf { tasks > 0 },
        (if (appointments == 1) t("1 cita", "1 appointment") else t("$appointments citas", "$appointments appointments")).takeIf { appointments > 0 },
    ).joinToString(", ")
    Column(
        modifier.selectable(isChosen, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).semantics { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // It grows with the text, as far as the width of a day lets it.
        val circle = with(LocalDensity.current) { 32.sp.toDp() }.coerceIn(32.dp, 44.dp)
        val look = when {
            isChosen -> Modifier.background(colors.primary, CircleShape)
            isToday -> Modifier.border(1.5.dp, colors.primary, CircleShape)
            else -> Modifier
        }
        Box(Modifier.size(circle).then(look), contentAlignment = Alignment.Center) {
            Text(
                "${date.day}", Modifier.clearAndSetSemantics {}, maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isChosen) colors.onPrimary else if (isInside) colors.onSurface else colors.outline,
            )
        }
        Row(Modifier.padding(top = 3.dp, bottom = 4.dp).height(7.dp), Arrangement.spacedBy(4.dp)) {
            if (tasks > 0) Mark(isTask = true, 7.dp)
            if (appointments > 0) Mark(isTask = false, 7.dp)
        }
        // If they do not all fit, the last line says how many are left.
        val fit = if (entries.size > names) names - 1 else names
        for (text in entries.take(fit).map { it.name } + listOfNotNull("+${entries.size - fit}".takeIf { entries.size > fit })) Text(
            text, Modifier.fillMaxWidth().padding(horizontal = 3.dp).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = if (isInside) colors.onSurfaceVariant else colors.outline,
        )
    }
}

/** Full for what is of the person, and a ring for an appointment, so that they are told apart also without colours. */
@Composable
private fun Mark(isTask: Boolean, size: Dp) = Box(
    Modifier.size(size).then(
        if (isTask) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
        else Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
    ),
)

/** The name of a day, which opens the whole of it, also with what is done nearly every day. */
@Composable
private fun DayHeader(date: LocalDate, today: LocalDate, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 8.dp)
        .clickable(role = Role.Button, onClickLabel = t("Ver el día entero", "See the whole day"), onClick = onClick)
        .semantics { heading() }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        when (date) {
            today -> t("Hoy", "Today") + ", " + longDate(date)
            else -> longDate(date).replaceFirstChar { it.uppercase() }
        },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun EntryRow(entry: Entry, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().underlined().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = if (isWide) 20.dp else 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.width(26.dp).semantics { contentDescription = if (entry.action != null) t("Tarea", "Task") else t("Cita", "Appointment") }) { Mark(entry.action != null, 10.dp) }
    Column(Modifier.weight(1f)) {
        Text(entry.name, style = MaterialTheme.typography.bodyLarge)
        entry.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
