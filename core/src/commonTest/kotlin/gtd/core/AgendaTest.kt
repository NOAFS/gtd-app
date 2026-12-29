// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.DayOfWeek.FRIDAY
import kotlinx.datetime.DayOfWeek.MONDAY
import kotlinx.datetime.DayOfWeek.WEDNESDAY
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** March 2026 starts on a Sunday, so the 2nd is a Monday. */
private fun march(day: Int) = LocalDate(2026, 3, day)
private val MON = march(2)

private var sequence = 0L

private fun routine(
    cadence: Cadence,
    window: Period = Period.DAY,
    ifMissed: IfMissed = IfMissed.WAITS,
    from: LocalDate = MON,
    variants: Variants? = null,
    direction: Direction = Direction.DO,
    importance: Importance = Importance.IMPORTANT,
    status: Timeline<Status> = emptyMap(),
) = Action(
    id = "a", name = "a", created = from, importance = importance, variants = variants, status = status,
    routine = mapOf(from to Routine(cadence, window, ifMissed, direction)),
)

private fun record(
    type: RecordType,
    day: LocalDate,
    occasion: LocalDate? = day,
    to: LocalDate? = null,
    variant: String? = null,
    measures: Map<String, Double> = emptyMap(),
    cancels: Set<String> = emptySet(),
): Record {
    sequence++
    return Record("r$sequence", "a", type, day, sequence, occasion, to, variant, cancels = cancels, measures = measures)
}

private fun done(day: LocalDate, occasion: LocalDate? = day, variant: String? = null) =
    record(RecordType.DONE, day, occasion, variant = variant)

private fun Action.on(day: LocalDate, vararg records: Record) =
    Agenda(listOf(this), RecordBook.of(records.toList())).today(day).pending.singleOrNull()

private fun Action.dueDays(days: IntRange, vararg records: Record) =
    days.filter { on(march(it), *records) != null }

private val daily = Cadence.Every(1, Period.DAY, MON)

class AgendaTest {
    @Test fun theDayChangesAtFour() {
        assertEquals(march(1), effectiveDay(LocalDateTime(2026, 3, 2, 3, 59)))
        assertEquals(march(2), effectiveDay(LocalDateTime(2026, 3, 2, 4, 0)))
    }

    @Test fun aHabitExpiresAndATaskWaits() {
        val days = Cadence.Weekdays(setOf(MONDAY, WEDNESDAY, FRIDAY))
        assertEquals(listOf(2, 4, 6), routine(days, ifMissed = IfMissed.EXPIRES).dueDays(2..8))
        val waiting = routine(days)
        assertEquals((2..8).toList(), waiting.dueDays(2..8))
        assertTrue(waiting.on(march(3))!!.late)
        assertFalse(waiting.on(march(4))!!.late)
    }

    @Test fun twoMissesNeverPileUp() {
        val a = routine(daily)
        assertNull(a.on(march(9), done(march(9))))
    }

    @Test fun everyThreeDays() {
        val a = routine(Cadence.Every(3, Period.DAY, MON), ifMissed = IfMissed.EXPIRES)
        assertEquals(listOf(2, 5, 8, 11), a.dueDays(2..12))
    }

    @Test fun everyTwoWeeksWithinTheWeek() {
        val a = routine(Cadence.Every(2, Period.WEEK, march(4)), Period.WEEK, IfMissed.EXPIRES)
        assertEquals((2..8) + (16..22), a.dueDays(2..29))
        assertTrue(a.on(march(8))!!.lastChance)
        assertFalse(a.on(march(7))!!.lastChance)
        assertEquals(emptyList(), a.dueDays(6..15, done(march(5), MON)))
    }

    @Test fun monthlyOnThe31stFallsOnTheLastDayOfShortMonths() {
        val start = LocalDate(2026, 1, 31)
        val a = routine(Cadence.Every(1, Period.MONTH, start), from = start)
        assertEquals(
            listOf(start, LocalDate(2026, 2, 28), march(31), LocalDate(2026, 4, 30)),
            a.occasions(start, LocalDate(2026, 5, 1)).map { it.start },
        )
    }

    @Test fun afterLastCountsFromTheDayItWasDone() {
        val a = routine(Cadence.AfterLast(5, Period.DAY, march(3)))
        assertEquals((3..6).toList(), a.dueDays(2..6))
        assertEquals((11..14).toList(), a.dueDays(6..14, done(march(6), march(3))))
        assertFailsWith<IllegalArgumentException> {
            Routine(Cadence.AfterLast(1, Period.DAY, MON), ifMissed = IfMissed.EXPIRES)
        }
    }

    @Test fun reviewsComeBackFurtherAndFurtherApart() {
        val a = routine(Cadence.AfterLast(7, Period.DAY, march(3), before = listOf(1, 2, 3)))
        // Done for another reason before the reviews started.
        val earlier = done(march(2))
        fun next(vararg records: Record) = Agenda(listOf(a), RecordBook.of(records.toList() + earlier)).comesBack(a, march(20))
        assertEquals(march(3), next())
        val first = done(march(3))
        assertEquals(march(4), next(first))
        // On both phones it counts once.
        assertEquals(march(4), next(first, done(march(3))))
        // Late, so the next one is counted from then.
        val second = done(march(6), march(4))
        assertEquals(march(8), next(first, second))
        assertEquals((4..5).toList(), a.dueDays(3..5, first))
        // Leaving one out repeats the same wait.
        assertEquals(march(10), next(first, second, record(RecordType.SKIPPED, march(8))))
        val third = done(march(8))
        assertEquals(march(11), next(first, second, third))
        assertEquals(march(18), next(first, second, third, done(march(11))))
        assertEquals(march(25), next(first, second, third, done(march(11)), done(march(18))))
        assertEquals(march(9), next(first, second, record(RecordType.POSTPONED, march(8), to = march(9))))
        // Undone, it is as if it had not been.
        assertEquals(march(4), next(first, second, record(RecordType.UNDONE, march(6), cancels = setOf(second.id))))
        assertEquals(listOf(3, 4, 6, 9, 16, 23).map(::march), Agenda(listOf(a), RecordBook.EMPTY).comingIfDone(a, march(3), 6))
        assertEquals(listOf(20, 22, 25).map(::march), Agenda(listOf(a), RecordBook.of(listOf(first))).comingIfDone(a, march(20), 3))
        assertFailsWith<IllegalArgumentException> { Cadence.AfterLast(1, Period.WEEK, MON, listOf(1)) }
        assertNull(Agenda(emptyList(), RecordBook.EMPTY).comesBack(routine(daily), MON))
    }

    @Test fun whatWasSavedBeforeThereWereReviewsIsRead() {
        val json = kotlinx.serialization.json.Json
        val old = """{"cadence":{"type":"gtd.core.Cadence.AfterLast","n":5,"unit":"DAY","first":"2026-03-03"}}"""
        assertEquals(Routine(Cadence.AfterLast(5, Period.DAY, march(3))), json.decodeFromString(Routine.serializer(), old))
    }

    @Test fun threeTimesAWeek() {
        val a = routine(Cadence.Quota(3, Period.WEEK), ifMissed = IfMissed.EXPIRES)
        val two = arrayOf(done(march(2), MON), done(march(4), MON))
        assertNull(a.on(march(4), *two))
        assertEquals(2, a.on(march(5), *two)!!.doneTimes)
        assertTrue(a.on(march(8), *two)!!.lastChance)
        assertNull(a.on(march(8), *two, done(march(6), MON)))
        assertEquals(0, a.on(march(9), *two)!!.doneTimes)
    }

    @Test fun markingTwiceOnTheSameDayCountsOnce() {
        val a = routine(Cadence.Quota(2, Period.WEEK), ifMissed = IfMissed.EXPIRES)
        assertEquals(1, a.on(march(5), done(march(3), MON), done(march(3), MON))!!.doneTimes)
    }

    @Test fun undoingOnlyCancelsTheMarksItSaw() {
        val a = routine(daily)
        val seen = done(MON)
        val undo = record(RecordType.UNDONE, MON, cancels = setOf(seen.id))
        assertTrue(a.on(MON, seen, undo) != null)
        assertNull(a.on(MON, seen, undo, done(MON)))
    }

    @Test fun postponing() {
        val habit = routine(Cadence.Every(7, Period.DAY, MON), ifMissed = IfMissed.EXPIRES)
        assertEquals(listOf(5, 9), habit.dueDays(2..9, record(RecordType.POSTPONED, MON, MON, march(5))))
        val waits = routine(Cadence.Every(7, Period.DAY, MON))
        assertEquals((5..9).toList(), waits.dueDays(2..9, record(RecordType.POSTPONED, MON, MON, march(5))))
    }

    @Test fun aPauseHidesTheRoutineAndIsNotAMiss() {
        val a = routine(
            daily, ifMissed = IfMissed.EXPIRES,
            status = mapOf(march(4) to Status.PAUSED, march(7) to Status.ACTIVE),
        )
        assertEquals(listOf(2, 3, 7, 8), a.dueDays(2..8))
        val c = Agenda(listOf(a), RecordBook.of(listOf(done(MON)))).consistency(a, MON, march(8), march(9))
        assertEquals(Consistency(fulfilled = 1, missed = 3, neutral = 0), c)

        val weekly = routine(
            Cadence.Quota(1, Period.WEEK), ifMissed = IfMissed.EXPIRES,
            status = mapOf(march(4) to Status.PAUSED, march(7) to Status.ACTIVE),
        )
        assertEquals(listOf(2, 3, 7, 8), weekly.dueDays(2..8))
        assertEquals(Consistency(0, 0, 1), Agenda(listOf(weekly), RecordBook.of(emptyList())).consistency(weekly, MON, march(8), march(9)))
    }

    @Test fun whatComesOnceAMonthIsNotLostInAPause() {
        fun paused(cadence: Cadence, ifMissed: IfMissed = IfMissed.WAITS) = routine(
            cadence, ifMissed = ifMissed, status = mapOf(march(4) to Status.PAUSED, march(12) to Status.ACTIVE),
        )
        val bill = paused(Cadence.Every(1, Period.MONTH, march(10)))
        assertEquals((12..15).toList(), bill.dueDays(2..15))
        assertEquals(emptyList(), bill.dueDays(2..15, done(march(12), march(10))))
        assertEquals(Consistency(0, 0, 1), Agenda(listOf(bill), RecordBook.EMPTY).consistency(bill, MON, march(20), march(21)))
        // What comes back soon, or expires, is not asked for late.
        assertEquals(listOf(17, 18), paused(Cadence.Every(1, Period.WEEK, march(10))).dueDays(2..18))
        assertEquals(emptyList(), paused(Cadence.Every(1, Period.MONTH, march(10)), IfMissed.EXPIRES).dueDays(2..15))
    }

    @Test fun changingTheRoutineDoesNotRewriteThePast() {
        val a = routine(daily, ifMissed = IfMissed.EXPIRES).let {
            it.copy(
                routine = it.routine +
                    (march(9) to Routine(Cadence.Weekdays(setOf(FRIDAY)), ifMissed = IfMissed.EXPIRES)),
            )
        }
        assertEquals((2..8) + 13, a.dueDays(2..15))
        assertEquals(8, a.occasions(MON, march(15)).size)
    }

    @Test fun avoidingCountsAsOvercomeUnlessMarked() {
        val a = routine(daily, ifMissed = IfMissed.EXPIRES, direction = Direction.AVOID)
        val agenda = Agenda(listOf(a), RecordBook.of(listOf(record(RecordType.HAPPENED, march(3)))))
        assertEquals(emptyList(), agenda.today(march(3)).pending)
        assertEquals(1, agenda.today(march(3)).avoid.single().records.size)
        assertEquals(Consistency(6, 1, 0), agenda.consistency(a, MON, march(8), march(9)))
    }

    @Test fun variantsInOrderDoNotSkipAMissedOne() {
        val a = routine(daily, variants = Variants(listOf("A", "B", "C"), VariantRule.InOrder))
        assertEquals("A", a.on(MON)!!.variant)
        assertEquals("B", a.on(march(3), done(MON, variant = "A"))!!.variant)
        assertEquals("B", a.on(march(6), done(MON, variant = "A"))!!.variant)
        assertEquals("A", a.on(march(4), done(march(3), variant = "C"))!!.variant)
    }

    @Test fun oneWeekInSixIsLighter() {
        val a = routine(daily, variants = Variants(listOf("normal", "light"), VariantRule.EveryWeeks(6, MON)))
        val light = (0 until 84).filter { a.on(MON.plusDays(it))!!.variant == "light" }
        assertEquals((35..41) + (77..83), light)
    }

    @Test fun betweenLighterWeeksTheRestGoInOrder() {
        val names = listOf("legs", "arms", "back", "light")
        val a = routine(daily, variants = Variants(names, VariantRule.EveryWeeks(2, MON)))
        val records = ArrayList<Record>()
        val seen = (0 until 16).map { n ->
            val day = MON.plusDays(n)
            a.on(day, *records.toTypedArray())!!.variant!!.also { records += done(day, variant = it) }
        }
        assertEquals(List(7) { names[it % 3] } + List(7) { "light" } + listOf("arms", "back"), seen)
    }

    @Test fun theComingDaysTakeTurnsWithTheVariants() {
        val names = listOf("legs", "arms", "back", "light")
        val twice = Cadence.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
        fun coming(rule: VariantRule, vararg records: Record) =
            Agenda(listOf(routine(twice, variants = Variants(names, rule))), RecordBook.of(records.toList()))
                .upcoming(MON, MON.plusDays(1), MON.plusDays(14)).flatMap { (_, list) -> list.map { it.variant } }
        // Monday is still to be done, so Thursday is already the next one.
        assertEquals(listOf("arms", "light", "light", "back"), coming(VariantRule.EveryWeeks(2, MON)))
        assertEquals(listOf("arms", "back", "light", "legs"), coming(VariantRule.InOrder, done(MON, variant = "legs")))
    }

    @Test fun aFarMonthKnowsWhoseTurnItIsAndWhatIsDue() {
        val a = routine(Cadence.Every(1, Period.WEEK, MON), variants = Variants(listOf("A", "B", "C"), VariantRule.InOrder))
        val due = Action("due", "due", MON, visibleFrom = march(4), due = march(24))
        fun seen(first: Int, last: Int) = Agenda(listOf(a, due, routine(daily).copy(id = "daily")), RecordBook.EMPTY)
            .upcoming(MON, march(first), march(last)).flatMap { (day, list) -> list.map { Triple(day.day, it.action.id, it.variant) } }
        assertEquals(listOf(Triple(23, "a", "A"), Triple(24, "due", null), Triple(30, "a", "B")), seen(20, 31))
        assertEquals(listOf(Triple(2, "a", "A")), seen(1, 8))
        assertEquals(emptyList(), Agenda(listOf(a), RecordBook.EMPTY).upcoming(march(20), MON, march(8)))
    }

    @Test fun whatWasDoneIsKnownByDay() {
        val once = Action("once", "once", MON)
        val daily = routine(daily)
        val book = RecordBook.of(listOf(done(march(3)), done(march(4), null).copy(id = "x", actionId = "once"), done(march(9), null).copy(id = "y", actionId = "once")))
        assertEquals(mapOf(march(4) to listOf(once to null)), Agenda(listOf(once, daily), book).doneIn(MON, march(8)))
    }

    @Test fun aFarDayTellsOnlyWhatIsExpectedOnIt() {
        val day = MON.plusDays(700) // A Monday.
        val far = listOf(
            routine(daily).copy(id = "daily"),
            routine(Cadence.Weekdays(setOf(DayOfWeek.TUESDAY))).copy(id = "tuesdays"),
            routine(Cadence.Every(1, Period.WEEK, MON)).copy(id = "mondays"),
            Action("due", "due", MON, due = day), Action("seen", "seen", MON, due = day, visibleFrom = MON),
            Action("before", "before", MON, due = day.minusDays(1)), Action("whenever", "whenever", MON),
        )
        val expected = Agenda(far, RecordBook.of(emptyList())).expectedOn(day)
        assertEquals(setOf("daily", "mondays", "due", "seen"), expected.map { it.action.id }.toSet())
        assertEquals(false, expected.any { it.isPressing })
    }

    @Test fun whatHasNoMarginLeftSaysSoEvenOnceDone() {
        val a = routine(Cadence.Every(2, Period.WEEK, MON), window = Period.WEEK)
        fun today(day: LocalDate, vararg records: Record) = Agenda(listOf(a), RecordBook.of(records.toList())).today(day)
        assertEquals(listOf(false, true, true), listOf(7, 8, 9).map { today(march(it)).pending.single().isPressing })
        assertEquals(listOf(false, true, true), listOf(7, 8, 9).map { today(march(it), done(march(it), MON)).done.single().wasPressing })
    }

    @Test fun aMinimumDayAsksOnlyForTheEssential() {
        val essential = routine(daily, importance = Importance.ESSENTIAL)
        val other = routine(daily, ifMissed = IfMissed.EXPIRES).copy(id = "b")
        val chosen = Action("c", "c", MON)
        val agenda = Agenda(listOf(other, essential, chosen), RecordBook.of(emptyList()), mapOf(MON.toString() to DayChoice(MON.toString(), "c", minimum = true)))
        assertEquals(listOf("c", "a") to listOf("b"), agenda.today(MON).run { pending.map { it.action.id } to paused.map { it.action.id } })
        assertEquals(Consistency(0, 0, 1), agenda.consistency(other, MON, MON, march(3)))
        assertEquals(Consistency(0, 1, 0), agenda.consistency(essential, MON, MON, march(3)))
    }

    @Test fun oneOffActions() {
        val a = Action("a", "a", MON, due = march(5))
        assertEquals(listOf(5, 6), a.dueDays(2..6))
        assertTrue(a.on(march(6))!!.late)
        assertEquals(listOf(a), Agenda(listOf(a), RecordBook.of(emptyList())).next(MON))
        assertEquals(emptyList(), Agenda(listOf(a), RecordBook.of(listOf(done(MON, null)))).next(march(3)))
        val hidden = a.copy(due = null, visibleFrom = march(4))
        assertEquals(emptyList(), Agenda(listOf(hidden), RecordBook.of(emptyList())).next(march(3)))
        assertEquals(listOf(hidden), Agenda(listOf(hidden), RecordBook.of(emptyList())).next(march(4)))
    }

    /** Two phones receive the same records in different order, some of them twice. */
    @Test fun theOrderInWhichRecordsArriveDoesNotMatter() {
        val random = Random(7)
        repeat(300) {
            val a = routine(
                listOf(daily, Cadence.Quota(3, Period.WEEK), Cadence.AfterLast(2, Period.DAY, MON)).random(random),
                variants = Variants(listOf("A", "B"), VariantRule.InOrder),
            )
            val records = mutableListOf<Record>()
            repeat(20) {
                val day = MON.plusDays(random.nextInt(14))
                val occasion = if (a.routine.values.first().cadence is Cadence.Quota) startOf(Period.WEEK, day) else day
                val type = RecordType.entries.random(random)
                records += record(
                    type, day, occasion, to = day.plusDays(2).takeIf { type == RecordType.POSTPONED },
                    variant = listOf("A", "B").random(random), measures = mapOf("m" to random.nextDouble()),
                    cancels = if (type == RecordType.UNDONE) records.take(2).map { it.id }.toSet() else emptySet(),
                )
            }
            val one = Agenda(listOf(a), RecordBook.of(records))
            val other = Agenda(listOf(a), RecordBook.of((records + records.take(5)).shuffled(random)))
            for (n in 0..15) {
                val day = MON.plusDays(n)
                assertEquals(one.today(day), other.today(day))
            }
        }
    }

    // Found in the audit before the first version

    @Test fun changingToSeveralTimesAWeekStartsAtOnce() {
        val before = routine(daily, ifMissed = IfMissed.EXPIRES)
        // On Thursday the 5th it becomes something to do twice a week.
        val action = before.copy(routine = before.routine + (march(5) to Routine(Cadence.Quota(2, Period.WEEK), Period.WEEK, IfMissed.EXPIRES)))
        assertEquals(Occasion(march(5), march(8), 2, excused = true), action.on(march(5))?.occasion)
        assertEquals(march(9), action.on(march(9))?.occasion?.start)
        // Those days were never a whole week of the new rule, so they cannot be a miss.
        val agenda = Agenda(listOf(action), RecordBook.EMPTY)
        assertEquals(Consistency(0, 3, 1), agenda.consistency(action, MON, march(8), march(20)))
        // Asking for fewer times does not ask again for what is already done.
        val less = action.copy(routine = action.routine + (march(12) to Routine(Cadence.Quota(1, Period.WEEK), Period.WEEK, IfMissed.EXPIRES)))
        assertEquals(march(9), less.on(march(12))?.occasion?.start)
        // What was done with the old rule stays done.
        assertEquals(Consistency(3, 0, 1), Agenda(listOf(action), RecordBook.of((2..4).map { done(march(it)) })).consistency(action, MON, march(8), march(20)))
    }

    @Test fun whatIsAvoidedOnSomeDaysOnlyShowsOnThem() {
        val action = routine(Cadence.Weekdays(setOf(MONDAY)), ifMissed = IfMissed.EXPIRES, direction = Direction.AVOID)
        fun shown(day: Int, vararg records: Record) = Agenda(listOf(action), RecordBook.of(records.toList())).today(march(day)).avoid.size
        assertEquals(1, shown(2))
        assertEquals(0, shown(3))
        // If it was noted all the same, it has to be possible to see it.
        assertEquals(1, shown(3, record(RecordType.HAPPENED, march(3))))
    }

    @Test fun remindsAtEachTimeUntilItIsDone() {
        val day = LocalDate(2026, 3, 9)
        fun at(hour: Int, date: LocalDate = day) = LocalDateTime(date, LocalTime(hour, 0))
        fun times(vararg hours: Int) = membersOf(*hours.map { "${LocalTime(it, 0)}" }.toTypedArray())
        val action = Action("a", "a", day, due = day, time = LocalTime(16, 0), alsoAt = times(14, 18, 16, 1) + ("a newer kind" to true))
        fun agenda(vararg records: Record) = Agenda(listOf(action), RecordBook.EMPTY + records.toList())
        fun all(agenda: Agenda) = generateSequence(agenda.nextReminder(at(5), 4)) { agenda.nextReminder(it, 4) }.toList()
        // One in the morning is at the end of the day.
        assertEquals(listOf(at(14), at(16), at(18), at(1, day.plusDays(1))), all(agenda()))
        assertEquals(emptyList(), all(agenda(Record("d", "a", RecordType.DONE, day, 1))))
        // If the phone was off at several of them, it comes once.
        assertEquals(listOf("a"), agenda().reminders(at(14), at(18), 4).map { it.action.id })
        assertEquals(emptyList(), agenda().reminders(at(15), LocalDateTime(day, LocalTime(15, 30)), 4))
        // Without its time there is none, as an older version that takes it away expects.
        assertEquals(null, Agenda(listOf(action.copy(time = null)), RecordBook.EMPTY).nextReminder(at(5), 4))
    }

    @Test fun theTimesOfAnActionChange() {
        fun h(hour: Int) = LocalTime(hour, 0)
        fun Action.all() = time to otherTimes
        val none = Action("a", "a", LocalDate(2026, 3, 9))
        val both = none.at(h(14)).alsoAt(null, h(16))
        assertEquals(h(14) to listOf(h(16)), both.all())
        assertEquals(both, both.alsoAt(null, h(14)).alsoAt(null, h(16)))
        assertEquals(h(14) to listOf(h(17)), both.alsoAt(h(16), h(17)).all())
        assertEquals(h(14) to emptyList(), both.alsoAt(h(16), null).all())
        assertEquals(h(16) to emptyList(), both.at(h(16)).all())
        // What is left is still an hour of the action.
        assertEquals(h(16) to emptyList(), both.at(null).all())
        assertEquals(none, both.at(null).at(null))
        // What an older version left behind does not come back with a new time.
        assertEquals(h(9) to emptyList(), both.copy(time = null).at(h(9)).all())
    }

    @Test fun remindsOnceOfWhatHasATime() {
        val monday = LocalDate(2026, 3, 9)
        val nine = LocalTime(9, 0)
        fun day(n: Int, hour: Int = 9) = LocalDateTime(monday.plusDays(n), LocalTime(hour, 0))
        fun agenda(action: Action, vararg records: Record) =
            Agenda(listOf(action, Action("other", "no time", monday, due = monday)), RecordBook.EMPTY + records.toList())
        fun all(agenda: Agenda, days: Int = 8) = generateSequence(agenda.nextReminder(day(0, 0), 4)) { agenda.nextReminder(it, 4) }
            .takeWhile { it < day(days, 0) }.map { it.date.day - 9 to it.hour }.toList()

        val once = Action("a", "a", monday, due = monday.plusDays(1), time = nine)
        assertEquals(listOf(1 to 9), all(agenda(once)))
        assertEquals(listOf("a"), agenda(once).reminders(day(1), day(1), 4).map { it.action.id })
        assertEquals(emptyList(), agenda(once).reminders(day(1, 10), day(2, 20), 4))
        // Postponed to Thursday, or done.
        assertEquals(listOf(3 to 9), all(agenda(once, Record("p", "a", RecordType.POSTPONED, monday, 1, postponedTo = monday.plusDays(3)))))
        assertEquals(emptyList(), all(agenda(once, Record("d", "a", RecordType.DONE, monday, 1))))

        fun routine(cadence: Cadence, window: Period = Period.DAY, ifMissed: IfMissed = IfMissed.EXPIRES, time: LocalTime = nine) =
            Action("a", "a", monday, time = time, routine = mapOf(monday to Routine(cadence, window, ifMissed)))
        assertEquals((0..2).map { it to 9 }, all(agenda(routine(Cadence.Every(1, Period.DAY, monday))), days = 3))
        // Late, it does not insist.
        assertEquals(listOf(0 to 9, 7 to 9), all(agenda(routine(Cadence.Every(1, Period.WEEK, monday), ifMissed = IfMissed.WAITS))))
        // With the whole week, the first day, halfway, and the last chance.
        assertEquals(listOf(0 to 9, 2 to 9, 6 to 9, 7 to 9), all(agenda(routine(Cadence.Every(1, Period.WEEK, monday), Period.WEEK))))
        // An action between two days too, although until the last one it is only in Next.
        fun between(last: Int) = once.copy(visibleFrom = monday, due = monday.plusDays(last))
        assertEquals(listOf(0 to 9, 2 to 9, 6 to 9), all(agenda(between(6))))
        assertEquals(listOf(0 to 9, 1 to 9, 3 to 9), all(agenda(between(3))))
        assertEquals(listOf(0 to 9, 2 to 9), all(agenda(between(2))))
        assertEquals(emptyList(), all(agenda(between(6), Record("d", "a", RecordType.DONE, monday, 1))))
        // One in the morning still belongs to the day before.
        val night = agenda(routine(Cadence.Every(1, Period.WEEK, monday), time = LocalTime(1, 0)))
        assertEquals(day(1, 1), night.nextReminder(day(0, 9), 4))
        assertEquals(1, night.reminders(day(1, 1), day(1, 2), 4).size)
        assertEquals(null, agenda(once.copy(time = null)).nextReminder(day(0), 4))
    }

    @Test fun aReminderStaysUntilItIsDoneOrBeginsAgain() {
        val monday = LocalDate(2026, 3, 9)
        val nine = LocalTime(9, 0)
        fun stays(action: Action, days: Int, vararg records: Record) =
            Agenda(listOf(action), RecordBook.EMPTY + records.toList()).isStillRecalled(monday, monday.plusDays(days), "a")
        fun routine(cadence: Cadence, window: Period = Period.DAY) = Action("a", "a", monday, time = nine, routine = mapOf(monday to Routine(cadence, window, IfMissed.EXPIRES)))
        val daily = routine(Cadence.Every(1, Period.DAY, monday))
        assertEquals(listOf(true, false), listOf(0, 1).map { stays(daily, it) })
        // On other days it stays until the next one, even if it can no longer be done today.
        val some = routine(Cadence.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
        assertEquals(listOf(true, true, false), (0..2).map { stays(some, it) })
        val weekly = routine(Cadence.Every(1, Period.WEEK, monday), Period.WEEK)
        assertEquals(listOf(true, true, false), listOf(1, 6, 7).map { stays(weekly, it) })
        val once = Action("a", "a", monday, due = monday, time = nine)
        assertTrue(stays(once, 20))
        fun done(day: Int, occasion: LocalDate?) = Record("d", "a", RecordType.DONE, monday.plusDays(day), 1, occasion)
        assertFalse(stays(once, 2, done(1, null)))
        assertFalse(stays(weekly, 2, done(1, monday)))
        assertFalse(Agenda(emptyList(), RecordBook.EMPTY).isStillRecalled(monday, monday, "a"))
    }

    @Test fun whatHasMarginCanPressTwoDaysBefore() {
        val monday = LocalDate(2026, 3, 9)
        fun pressing(cadence: Cadence, before: Int, vararg records: Record) = (0..6).filter { day ->
            val action = Action("a", "a", monday, routine = mapOf(monday to Routine(cadence, Period.WEEK, IfMissed.EXPIRES)))
            Agenda(listOf(action), RecordBook.EMPTY + records.toList(), daysBefore = before).today(monday.plusDays(day)).pending.singleOrNull()?.isPressing == true
        }
        val weekly = Cadence.Every(1, Period.WEEK, monday)
        assertEquals(listOf(6), pressing(weekly, 0))
        assertEquals(listOf(4, 5, 6), pressing(weekly, DAYS_EARLY))
        assertEquals(listOf(2, 3, 4, 5, 6), pressing(Cadence.Quota(3, Period.WEEK), DAYS_EARLY))
    }
}
