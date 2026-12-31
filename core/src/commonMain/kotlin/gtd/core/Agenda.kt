// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlin.concurrent.Volatile
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil

/** Something to do today. */
data class Pending(
    val action: Action,
    /** Null for one-off actions. */
    val occasion: Occasion?,
    val doneTimes: Int = 0,
    val variant: String? = null,
    val late: Boolean = false,
    /** Leaving it for tomorrow means missing it. */
    val lastChance: Boolean = false,
    val isTaskOfTheDay: Boolean = false,
    /** Its last chance is near, for a person who wants to see it before that. */
    val isNear: Boolean = false,
) {
    /** It has no margin left, however wide its window was, or so little that the person wants to know. */
    val isPressing: Boolean get() = late || lastChance || isNear

    /** As it is when nothing presses. */
    internal fun atEase() = copy(late = false, lastChance = false, isNear = false)
}

/** Something done today, with the [records] to cancel if the person undoes it. */
data class Done(
    val action: Action,
    val occasion: LocalDate?,
    val records: Set<String>,
    val variant: String?,
    val isTaskOfTheDay: Boolean,
    /** Whether it had no margin left before it was done. */
    val wasPressing: Boolean = false,
    val measures: Map<String, Double> = emptyMap(),
    val note: String = "",
    /** The [Record.sequence] of its first mark. */
    val sequence: Long = 0,
)

/** Something to avoid, with the times it has happened today. */
data class Avoided(val action: Action, val records: List<String>)

/** Something that ended without being marked. Perhaps it was done, and only the mark is missing. */
data class Unmarked(
    val pending: Pending,
    /** The last day on which it could be done. */
    val last: LocalDate,
    /** The days on which it can have been done, the latest first. */
    val days: List<LocalDate>,
)

/** The next time that a routine has to be done. */
data class NextTime(
    val occasion: Occasion,
    /** Which of the times of its occasion, from 1. */
    val number: Int,
    /** The last day on which it can be done, or the one it was left for. */
    val day: LocalDate,
    val variant: String?,
)

data class Today(
    val day: LocalDate,
    val pending: List<Pending>,
    /** In the order in which it was marked. */
    val done: List<Done>,
    val avoid: List<Avoided>,
    /** What advanced without being finished. */
    val advanced: List<Action> = emptyList(),
    /** What would be asked for if the person were not resting, or on a minimum day. It can still be done. */
    val paused: List<Pending> = emptyList(),
) {
    /** What can be done today, whether it is asked for or not. */
    fun toDo(actionId: String): Pending? = pending.firstOrNull { it.action.id == actionId } ?: paused.firstOrNull { it.action.id == actionId }

    val minutesLeft: Int get() = pending.sumOf { it.action.minutes ?: 0 }
}

/** How an occasion that has already ended came out. */
enum class Result { FULFILLED, MISSED, NEUTRAL }

/** What happened to the occasions of a routine. Misses are plain counts, never a streak. */
data class Consistency(val fulfilled: Int, val missed: Int, val neutral: Int)

/**
 * Answers questions about the records. Nothing it returns is stored: it always comes from what
 * was decided and what happened, so two phones with the same records always agree.
 */
class Agenda(
    private val actions: Collection<Action>,
    private val records: RecordBook,
    private val choices: Map<String, DayChoice> = emptyMap(),
    /** Actions of ordered projects whose turn has not come. They only appear if they have a date. */
    private val held: Set<String> = emptySet(),
    /** Those of [actions] that a rest pauses at some time, as they are without any rest, by their id. */
    private val withoutRests: Map<String, Action> = emptyMap(),
    /** How many days before its last chance something with margin begins to press. */
    private val daysBefore: Int = 0,
) {
    /** The screen, the widget and the reminders ask for the same day after each change. */
    @Volatile
    private var latest: Today? = null

    fun today(day: LocalDate): Today = latest?.takeIf { it.day == day } ?: findToday(day).also { latest = it }

    private fun findToday(day: LocalDate): Today {
        val choice = choices[day.toString()]
        val taskOfTheDay = choice?.task
        // Nearly always there are none, so the rest is not looked at.
        val advances = choice?.advanced?.filterValues { it }?.keys.orEmpty()
        fun hasAdvanced(action: Action) = action.id in advances && !action.isRoutine && isOpen(action)
        val active = activeOn(day)
        val rested = pausedByRest(day)
        fun isToAvoid(action: Action) = action.routineFor(day)?.direction == Direction.AVOID
        val (avoid, toDo) = active.partition(::isToAvoid)
        val (minimum, usual) = toDo.partition { isLeftOut(it, day) }
        // Choosing a task for the day says that it will be done, also while resting.
        val (chosen, paused) = (minimum + rested.filterNot(::isToAvoid)).partition { it.id == taskOfTheDay }
        fun asked(from: List<Action>) = from
            .filter { !hasAdvanced(it) }
            .mapNotNull { pendingOn(it, day, it.id == taskOfTheDay) }
            .sortedWith(
                compareBy(
                    { !it.isTaskOfTheDay }, { it.action.importance }, { !it.late }, { !it.lastChance },
                    { it.action.order }, { it.action.created }, { it.action.id },
                ),
            )
        return Today(
            day = day,
            // Nothing presses while resting.
            pending = asked(usual + chosen).map { if (it.isTaskOfTheDay && chosen.isNotEmpty()) it.atEase() else it },
            done = actions.mapNotNull { a ->
                val marks = of(a).filter { it.type == RecordType.DONE && it.day == day }
                marks.lastOrNull()?.let { last ->
                    val ids = marks.mapTo(LinkedHashSet()) { it.id }
                    Done(a, last.occasion, ids, last.variant, a.id == taskOfTheDay, wasPressing(a, day, ids), last.measures, last.note, marks.first().sequence)
                }
            }.sortedBy { it.sequence },
            avoid = avoid.mapNotNull { a ->
                val happened = of(a).filter { it.type == RecordType.HAPPENED && it.day == day }.map { it.id }
                Avoided(a, happened).takeIf { happened.isNotEmpty() || a.occasions(day, day).isNotEmpty() }
            },
            advanced = (active + rested).filter(::hasAdvanced),
            paused = asked(paused).map { it.atEase() },
        )
    }

    /** What only a rest pauses on [day], as it would be without it. */
    private fun pausedByRest(day: LocalDate): List<Action> = if (withoutRests.isEmpty()) emptyList() else actions.mapNotNull { action ->
        withoutRests[action.id]?.takeIf { it.created <= day && action.statusAt(day) != Status.ACTIVE && it.statusAt(day) == Status.ACTIVE }
    }

    /** One-off actions that can be done now but are not asked for today. */
    fun next(day: LocalDate): List<Action> {
        val today = today(day).run { pending.map { it.action.id } + advanced.map { it.id } }.toHashSet()
        return possible(activeOn(day).filterNot { isLeftOut(it, day) }, day, today)
    }

    private fun activeOn(day: LocalDate) = actions.filter { it.created <= day && it.statusAt(day) == Status.ACTIVE }

    /** What would be in [next] if the person were not resting, or on a minimum day. */
    fun nextPaused(day: LocalDate): List<Action> {
        val rested = pausedByRest(day) + if (isMinimum(day)) activeOn(day).filter { isLeftOut(it, day) } else emptyList()
        return if (rested.isEmpty()) rested else possible(rested, day, today(day).run { (pending + paused).map { it.action.id } + advanced.map { it.id } }.toHashSet())
    }

    private fun possible(from: List<Action>, day: LocalDate, today: Set<String>): List<Action> =
        from.filter {
            !it.isRoutine && it.id !in held && it.id !in today && isOpen(it) && (hiddenUntil(it) ?: day) <= day
        }.sortedWith(compareBy({ it.importance }, { it.due == null }, { it.due }, { it.order }, { it.created }, { it.id }))

    /** The action with its steps as they stand on [day]: in a routine, each occasion starts with none done. */
    fun withStepsOn(day: LocalDate, action: Action): Action =
        if (action.isRoutine && action.steps.isNotEmpty()) withSteps(action, currentOccasion(action, day)) else action

    /** The first day of the occasion of a routine that is open on [day]. */
    fun occasionOn(day: LocalDate, action: Action): LocalDate? = if (action.isRoutine) currentOccasion(action, day)?.start else null

    private fun withSteps(action: Action, o: Occasion?): Action =
        if (action.steps.values.none { it.done && it.occasion != o?.start }) action
        else action.copy(steps = action.steps.mapValues { (_, s) -> s.copy(done = s.done && s.occasion == o?.start) })

    /** What can be done on [day], also if it is not asked for until later. */
    fun toDo(day: LocalDate, actionId: String): Pending? =
        today(day).toDo(actionId) ?: next(day).firstOrNull { it.id == actionId }?.let { Pending(it, null) }

    /**
     * What has to be recalled on [day], with each of its times. What takes several days is recalled on the
     * first one, halfway and on the last chance, and what is late no more: it is in sight, and that is enough.
     */
    private fun remindersOn(day: LocalDate): List<Pair<LocalTime, Pending>> {
        // Until its last day, an action that has one is only in Next.
        val coming = next(day).filter { it.visibleFrom != null && it.due != null }.map { Pending(it, null) }
        return (today(day).pending + coming).filter { isRecalledOn(day, it) }.flatMap { p ->
            (listOfNotNull(p.action.time) + p.action.otherTimes).map { it to p }
        }
    }

    private fun isRecalledOn(day: LocalDate, p: Pending): Boolean {
        val first = firstDayOf(p)
        if (p.lastChance || p.isTaskOfTheDay || first == day) return true
        val last = if (p.occasion != null) p.occasion.end else p.action.due
        if (first == null || last == null || postponedTo(p.action, p.occasion) != null) return false
        return day == middleOf(first, last) || p.occasion == null && day == last
    }

    /** The day on which half the time has gone, rather early than late: Wednesday from Monday to Sunday. Null if it is too short. */
    private fun middleOf(first: LocalDate, last: LocalDate): LocalDate? =
        ((first.daysUntil(last) + 1) / 2 - 1).takeIf { it > 0 }?.let(first::plusDays)

    private fun firstDayOf(p: Pending): LocalDate? =
        postponedTo(p.action, p.occasion) ?: p.occasion?.start ?: hiddenUntil(p.action) ?: p.action.due

    /** What is done nearly every day would hide the rest where many days are seen together. */
    private fun isRare(action: Action, today: LocalDate) = !action.isRoutine || action.routineFor(today)?.cadence?.isFrequent != true

    /**
     * What is asked for [today] and what begins to be asked for, or is due, on each day after it, if
     * nothing changes until then. Only the days between [first] and [last], and without what is done
     * nearly every day.
     */
    fun upcoming(today: LocalDate, first: LocalDate, last: LocalDate): List<Pair<LocalDate, List<Pending>>> {
        val rare = actions.filter { isRare(it, today) && (it.isRoutine || isOpen(it)) }
        // Variants take turns, so each one counts on the ones before being done, also those before [first].
        var turns = records
        fun Pending.withTurn(day: LocalDate): Pending {
            if (variant == null) return this
            val turn = Agenda(listOf(action), turns).variantFor(action, day)
            turns += listOf(Record("turn-$day-${action.id}", action.id, RecordType.DONE, day, 0, occasion?.start, variant = turn))
            return copy(variant = turn)
        }
        val all = Agenda(rare, records, held = held)
        val inTurns = Agenda(rare.filter { it.variants != null }, records, held = held)
        return daysFrom(today).takeWhile { it <= last }.map { day ->
            day to (if (day < first) inTurns else all).today(day).pending
                .filter { day == today || all.firstDayOf(it) == day || !it.action.isRoutine && it.action.due == day }.map { it.withTurn(day) }
                .sortedWith(compareBy({ it.action.time == null }, { it.action.time }))
        }.filter { (day, _) -> day >= first }.toList()
    }

    /** What was done on each day from [first] to [last], without what is done nearly every day, and as which variant. */
    fun doneIn(first: LocalDate, last: LocalDate): Map<LocalDate, List<Pair<Action, String?>>> = actions.filter { isRare(it, last) }.flatMap { action ->
        of(action).filter { it.type == RecordType.DONE && it.day in first..last }.sortedBy { it.sequence }
            .associateBy { it.day }.values.map { it to action }
    }.sortedBy { (record, _) -> record.sequence }.groupBy({ (record, _) -> record.day }) { (record, action) -> action to record.variant }

    /**
     * What is expected on a [day] to come, also what is done nearly every day. What would be left from
     * the days before is not here, because nobody knows yet, nor which variant it will be the turn of.
     */
    fun expectedOn(day: LocalDate): List<Pending> = Agenda(actions, records, held = held).today(day).pending
        .filter { p -> firstDayOf(p) == day || if (p.action.isRoutine) p.occasion?.contains(day) == true else p.action.due == day }
        .map { it.copy(variant = null).atEase() }

    private fun timed() = Agenda(actions.filter { it.time != null }, records, choices, held)

    /**
     * Whether a reminder of [day] still makes sense [today]: what it recalls is still to be done, and has not begun
     * again. What comes nearly every day goes with its day, and the rest stays so that it is not forgotten.
     */
    fun isStillRecalled(day: LocalDate, today: LocalDate, actionId: String): Boolean {
        val action = actions.firstOrNull { it.id == actionId } ?: return false
        if (day > today || toDo(day, actionId) == null) return false
        return day == today || !action.isRoutine || action.occasions(day.plusDays(1), today).none { it.start > day }
    }

    /** What has to be recalled from one moment to another, both included, of the day in which the second one is. Each thing comes once. */
    fun reminders(from: LocalDateTime, to: LocalDateTime, changeHour: Int): List<Pending> {
        val day = effectiveDay(to, changeHour)
        return timed().remindersOn(day).filter { (time, _) -> momentOf(day, time, changeHour) in from..to }.map { it.second }.distinctBy { it.action.id }
    }

    /** When something will have to be recalled after [now], if nothing changes. */
    fun nextReminder(now: LocalDateTime, changeHour: Int): LocalDateTime? {
        val timed = timed()
        if (timed.actions.isEmpty()) return null
        return daysFrom(effectiveDay(now, changeHour)).take(NEAR_DAYS).firstNotNullOfOrNull { day ->
            timed.remindersOn(day).map { momentOf(day, it.first, changeHour) }.filter { it > now }.minOrNull()
        }
    }

    private fun daysFrom(day: LocalDate) = generateSequence(day) { it.plusDays(1) }

    /**
     * The occasions of [action] between [from] and [to]. Those that a rest paused from start to end
     * do not exist, unless something was done in them all the same. Those with a minimum day do, because
     * what waits comes back the day after, but missing them does not count.
     */
    fun occasionsOf(action: Action, from: LocalDate, to: LocalDate): List<Occasion> = withRests(action, from, to).let { all ->
        val days = if (action.importance == Importance.ESSENTIAL) emptyList() else minimumDays
        if (days.isEmpty()) all else all.map { o -> if (!o.excused && days.any { it in o }) o.copy(excused = true) else o }
    }

    private fun withRests(action: Action, from: LocalDate, to: LocalDate): List<Occasion> {
        val asked = action.occasions(from, to)
        val free = withoutRests[action.id] ?: return asked
        val done = records.doneDays(action.id).keys - asked.mapTo(HashSet()) { it.start }
        if (done.isEmpty()) return asked
        val others = free.occasions(from, to).filter { it.start in done }
        return if (others.isEmpty()) asked else (asked + others.map { it.copy(excused = true) }).sortedBy { it.start }
    }

    /** Occasions that had already ended by [today], between [from] and [to], and how they came out. */
    fun results(action: Action, from: LocalDate, to: LocalDate, today: LocalDate): List<Pair<Occasion, Result>> {
        val avoiding = action.routineFor(to)?.direction == Direction.AVOID
        return occasionsOf(action, from, to).filter { it.end < today && it.start >= from && it.end <= to }.map { o ->
            val failed = if (avoiding) {
                of(action).any { it.type == RecordType.HAPPENED && it.day in o }
            } else {
                doneDays(action, o).size < o.times
            }
            o to when {
                !failed -> Result.FULFILLED
                !avoiding && isNeutral(action, o) -> Result.NEUTRAL
                else -> Result.MISSED
            }
        }
    }

    fun consistency(action: Action, from: LocalDate, to: LocalDate, today: LocalDate): Consistency {
        val counts = results(action, from, to, today).groupingBy { it.second }.eachCount()
        fun count(result: Result) = counts[result] ?: 0
        return Consistency(count(Result.FULFILLED), count(Result.MISSED), count(Result.NEUTRAL))
    }


    private fun of(action: Action) = records.of(action.id)

    private val minimumDays: List<LocalDate> by lazy { choices.values.filter { it.minimum }.mapNotNull { runCatching { LocalDate.parse(it.id) }.getOrNull() } }

    private fun isMinimum(day: LocalDate) = choices[day.toString()]?.minimum ?: false

    /** On a minimum day only the essential is asked for, and the rest is paused as in a rest of one day. */
    private fun isLeftOut(action: Action, day: LocalDate) = action.importance != Importance.ESSENTIAL && isMinimum(day)

    private fun isOpen(action: Action) = isOpen(action, records)

    private fun postponedTo(action: Action, occasion: Occasion?) =
        of(action).lastOrNull { it.type == RecordType.POSTPONED && it.occasion == occasion?.start }?.postponedTo

    private fun hiddenUntil(action: Action) = postponedTo(action, null) ?: action.visibleFrom

    /** Marking it twice on the same day, or on both phones, counts once. */
    private fun doneDays(action: Action, o: Occasion): Set<LocalDate> =
        records.doneDays(action.id)[o.start].orEmpty()

    private fun isSkipped(action: Action, o: Occasion) =
        of(action).any { it.type == RecordType.SKIPPED && it.occasion == o.start }

    private fun isResolved(action: Action, o: Occasion) =
        doneDays(action, o).size >= o.times || isSkipped(action, o)

    private fun isNeutral(action: Action, o: Occasion) = o.excused || isSkipped(action, o)

    /**
     * The day on which each time that [action] was asked for, and not done, had to be done at the latest, from
     * [from] to [today]. What still has time after [today] is not here, nor is what was skipped, paused or left
     * out of a day on which only the essential counts.
     */
    internal fun notDone(action: Action, from: LocalDate, today: LocalDate): List<LocalDate> =
        lastDays(action, from, today).flatMap { (o, last) -> List(o?.run { times - doneDays(action, this).size } ?: 1) { last } }

    /** The same, with each occasion once. It has none if the action is not a routine. */
    private fun lastDays(action: Action, from: LocalDate, today: LocalDate): List<Pair<Occasion?, LocalDate>> {
        fun isAsked(day: LocalDate) = day in from..today && action.created <= day && action.statusAt(day) == Status.ACTIVE &&
            !isLeftOut(action, day)
        if (!action.isRoutine) return listOfNotNull((postponedTo(action, null) ?: action.due)?.takeIf { isOpen(action) && isAsked(it) }?.let { null to it })
        fun lastDay(o: Occasion) = postponedTo(action, o)?.let { maxOf(it, o.end) } ?: o.end
        // What was postponed until these days can have ended before them.
        val first = of(action).mapNotNull { r -> r.occasion?.takeIf { r.postponedTo?.let { it >= from } == true } }.minOrNull()?.let { minOf(it, from) } ?: from
        val calendar = occasionsOf(action, first, today).filter { o ->
            action.routineFor(o.start)?.direction != Direction.AVOID && !isNeutral(action, o) && lastDay(o) in from..today && !isResolved(action, o)
        }.map { it to lastDay(it) }
        val rule = action.routineFor(today) ?: return calendar
        // There is only one of these at a time: the next one is not known until it is done.
        val waiting = (rule.cadence as? Cadence.AfterLast)?.takeIf { rule.direction != Direction.AVOID }
            ?.let { afterLast(action, it, rule.window) }?.takeIf { isAsked(lastDay(it)) }
        return calendar + listOfNotNull(waiting?.let { it to lastDay(it) })
    }

    /**
     * What ended from [from] to [yesterday] without being marked, to ask whether it was done: the latest first,
     * and then as in Today. What is to be avoided is not asked: leaving it alone says that it did not happen.
     */
    fun unmarked(from: LocalDate, yesterday: LocalDate): List<Unmarked> = actions.flatMap { action ->
        lastDays(action, from, yesterday).mapNotNull { (o, last) ->
            // It was already said that day that it advanced.
            if (o == null && choices[last.toString()]?.advanced?.get(action.id) == true) return@mapNotNull null
            val done = o?.let { doneDays(action, it) }.orEmpty()
            val days = if (o == null || o.start == o.end) listOf(last)
            else generateSequence(last) { it.minusDays(1) }.takeWhile { it >= o.start }.filter { it >= action.created && it !in done }.toList()
            if (days.isEmpty()) return@mapNotNull null
            Unmarked(Pending(withSteps(action, o), o, done.size, variantFor(action, last)), last, days)
        }
    }.sortedWith(
        compareByDescending<Unmarked> { it.last }
            .thenBy { it.pending.action.importance }.thenBy { it.pending.action.order }.thenBy { it.pending.action.created }.thenBy { it.pending.action.id },
    )

    private fun pendingOn(action: Action, day: LocalDate, isTaskOfTheDay: Boolean): Pending? {
        if (!action.isRoutine) return oneOff(action, day, isTaskOfTheDay)
        val o = currentOccasion(action, day) ?: return null
        val done = doneDays(action, o)
        if (day in done) return null
        val left = o.times - done.size
        return Pending(
            action = withSteps(action, o),
            occasion = o,
            doneTimes = done.size,
            variant = variantFor(action, day),
            late = day > o.end,
            lastChance = o.end > o.start && day <= o.end && left >= day.daysUntil(o.end) + 1,
            isNear = daysBefore > 0 && o.end > o.start && day <= o.end && left + daysBefore >= day.daysUntil(o.end) + 1,
            isTaskOfTheDay = isTaskOfTheDay,
        )
    }

    private fun wasPressing(action: Action, day: LocalDate, done: Set<String>): Boolean {
        if (action.routineFor(day)?.isWide != true) return false
        val before = Agenda(listOf(action), RecordBook.of(of(action).filter { it.id !in done }), choices, daysBefore = daysBefore)
        return before.pendingOn(action, day, false)?.isPressing ?: false
    }

    private fun oneOff(action: Action, day: LocalDate, isTaskOfTheDay: Boolean): Pending? {
        if (!isOpen(action)) return null
        if (!isTaskOfTheDay) {
            if ((hiddenUntil(action) ?: day) > day) return null
            val asked = postponedTo(action, null) != null || (action.due ?: return null) <= day
            if (!asked) return null
        }
        return Pending(
            action = action,
            occasion = null,
            variant = null,
            late = action.due?.let { it < day } ?: false,
            isTaskOfTheDay = isTaskOfTheDay,
        )
    }

    /** The occasion that asks for attention on [day]. There is never more than one per routine. */
    private fun currentOccasion(action: Action, day: LocalDate): Occasion? {
        val rule = action.routineFor(day) ?: return null
        val cadence = rule.cadence
        if (cadence is Cadence.AfterLast) {
            return afterLast(action, cadence, rule.window).takeIf { it.start <= day && !isAway(action, it, day) }
        }
        // Nearly always the latest one is near, and looking through a whole year takes long.
        val latest = action.occasions(day.minusDays(NEAR_DAYS), day).lastOrNull()
            ?: action.occasions(day.minusDays(LOOK_BACK_DAYS), day).lastOrNull() ?: return null
        val open = latest.takeIf { (rule.ifMissed == IfMissed.WAITS || day in it) && !isResolved(action, it) }
        if (open != null && !isAway(action, open, day)) return open
        // Something that expires can still be moved to a later day, and then it shows only that day.
        if (of(action).none { it.postponedTo == day }) return null
        return action.occasions(day.minusDays(LOOK_BACK_DAYS), day)
            .lastOrNull { postponedTo(action, it) == day && !isResolved(action, it) }
    }

    private fun isAway(action: Action, o: Occasion, day: LocalDate) =
        postponedTo(action, o)?.let { it > day } ?: false

    /** When something counted from the last time comes back, or null if it is not counted so. */
    fun comesBack(action: Action, day: LocalDate): LocalDate? {
        val rule = action.routineFor(day) ?: return null
        val o = afterLast(action, rule.cadence as? Cadence.AfterLast ?: return null, rule.window)
        return postponedTo(action, o) ?: o.start
    }

    /** The next [count] days of something counted from the last time, if it is always done on its day. */
    fun comingIfDone(action: Action, today: LocalDate, count: Int): List<LocalDate> {
        var book = records
        return (1..count).mapNotNull { n ->
            val day = Agenda(listOf(action), book).comesBack(action, today)?.let { maxOf(it, today) }
            if (day != null) book += listOf(Record("coming-$n", action.id, RecordType.DONE, day, Long.MAX_VALUE))
            day
        }
    }

    /**
     * The next time that [action] has to be done, today or later, or since before if it still waits. Null if it is not
     * a routine, if it is something to avoid or if it is paused and nobody knows until when.
     */
    fun nextTime(action: Action, today: LocalDate): NextTime? {
        val rule = action.routineFor(today) ?: action.routine.minByOrNull { it.key }?.value ?: return null
        fun lastDay(o: Occasion) = postponedTo(action, o)?.let { maxOf(it, o.end) } ?: o.end
        fun isAsked(o: Occasion) = !isResolved(action, o) && action.statusAt(maxOf(lastDay(o), today)) == Status.ACTIVE &&
            (action.routineFor(o.start) ?: rule).direction != Direction.AVOID
        fun coming(days: Int) = action.occasions(today, today.plusDays(days)).firstOrNull { !isAway(action, it, today) && isAsked(it) }
        // Hardly ever is there one, and looking through a whole year takes long.
        val left = if (of(action).none { r -> r.postponedTo?.let { it > today } == true }) emptyList()
        else action.occasions(today.minusDays(LOOK_BACK_DAYS), today).filter { isAway(action, it, today) && isAsked(it) }
        val cadence = rule.cadence
        val o = if (cadence is Cadence.AfterLast) afterLast(action, cadence, rule.window).takeIf(::isAsked)
        else currentOccasion(action, today)?.takeIf(::isAsked) ?: (
            left + listOfNotNull(coming(NEAR_DAYS) ?: coming(LOOK_BACK_DAYS))
            // What begins takes the place of what was left for that same day.
        ).minWithOrNull(compareBy<Occasion> { postponedTo(action, it) ?: maxOf(it.start, today) }.thenByDescending { it.start })
        if (o == null) return null
        val done = doneDays(action, o)
        val first = maxOf(o.start, today).let { if (it in done) it.plusDays(1) else it }
        return NextTime(o, done.size + 1, lastDay(o), variantFor(action, first))
    }

    private fun afterLast(action: Action, cadence: Cadence.AfterLast, window: Period): Occasion {
        val marks = of(action).filter {
            // What was done before beginning to review, or before beginning again, does not count.
            (it.type == RecordType.DONE || it.type == RecordType.SKIPPED) && (!cadence.isSpaced || it.day >= cadence.first)
        }
        val last = marks.maxOfOrNull { it.day }
        val wait = if (!cadence.isSpaced) cadence.n else cadence.waitAfter(marks.filter { it.type == RecordType.DONE }.distinctBy { it.day }.size)
        val due = last?.plusPeriods(wait, cadence.unit) ?: cadence.first
        val start = startOf(window, due)
        return Occasion(if (last != null) maxOf(start, last.plusDays(1)) else start, endOf(window, due))
    }

    private fun variantFor(action: Action, day: LocalDate): String? {
        val variants = action.variants ?: return null
        val names = variants.names
        return when (val rule = variants.rule) {
            VariantRule.ByHand -> names.first()
            VariantRule.InOrder -> nextOf(names, action, day)
            is VariantRule.EveryWeeks -> {
                val weeks = startOf(Period.WEEK, rule.anchor).daysUntil(startOf(Period.WEEK, day)) / 7
                if (names.size == 1 || weeks.mod(rule.weeks) == rule.weeks - 1) names.last() else nextOf(names.dropLast(1), action, day)
            }
        }
    }

    /** The one after the last of [names] that was done. */
    private fun nextOf(names: List<String>, action: Action, day: LocalDate): String {
        val last = of(action).filter { it.type == RecordType.DONE && it.day < day && it.variant in names }.maxByOrNull { it.day }
        // indexOf is -1 when there is no earlier one, which gives the first.
        return names[(names.indexOf(last?.variant) + 1) % names.size]
    }

    companion object {
        /** Whether a one-off action is still to be done. */
        fun isOpen(action: Action, records: RecordBook) =
            records.of(action.id).none { it.type == RecordType.DONE || it.type == RecordType.SKIPPED }

        /** Something waiting for longer than this belongs in the review, not in today. */
        private const val LOOK_BACK_DAYS = 400
        private const val NEAR_DAYS = 40
    }
}
