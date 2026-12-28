// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** Something that grows with what is done, such as strength. It has no levels and no end. */
@Serializable
data class Attribute(override val id: String, val name: String, val order: Double = 0.0) : Entity

/** What doing an action once gives. */
@Serializable
data class Gain(
    /** By the id of the attribute. */
    val attributes: Map<String, Int> = emptyMap(),
    val coins: Int = 0,
    /** Missing it takes away the same, once. */
    val penalty: Boolean = false,
) {
    val isEmpty: Boolean get() = attributes.values.all { it == 0 } && coins == 0

    /** Whether both give the same, also if one of them says that it gives nothing of something. */
    fun isLike(other: Gain) =
        coins == other.coins && penalty == other.penalty && attributes.filterValues { it != 0 } == other.attributes.filterValues { it != 0 }
}

/** Something the person gives themselves in exchange for coins. */
@Serializable
data class Prize(override val id: String, val name: String, val price: Int, val order: Double = 0.0) : Entity

/** A prize that was taken. It keeps the name and price of that day. */
@Serializable
data class Purchase(
    override val id: String,
    val name: String,
    val price: Int,
    val day: LocalDate,
    val prize: String? = null,
) : Entity

/**
 * What stays of a deleted action that was done: what it had given by each day, and what the
 * statistics need. Deleting something does not take back what was earned or done.
 */
@Serializable
data class Kept(
    /** The one of the action. If it comes back, this no longer counts. */
    override val id: String,
    /** Empty if it gave nothing, because then nothing shows it. */
    val name: String,
    /** With a default because an empty map leaves nothing written, and without it nothing of this could be read. */
    val earned: Map<LocalDate, Gain> = emptyMap(),
    /** Whether it was a one-off action. */
    val once: Boolean = false,
    val minutes: Int? = null,
    /** The nearest one it was in. */
    val area: String? = null,
    /** Null in what was deleted before version 0.3.23, which did not keep it. */
    val importance: Importance? = null,
    /** The person wants its name to stay, also after the action is erased. */
    val named: Boolean = false,
) : Entity

/** What an action gave, or took away if [times] is negative, by one day. */
data class Earned(val actionId: String, val name: String, val day: LocalDate, val gain: Gain, val times: Int)

/**
 * The optional layer. Nothing is stored but how much each action gives from each date on, so that
 * changing it never touches what was already earned, and what the deleted ones gave.
 */
class Rewards(private val now: Snapshot, private val today: LocalDate) {
    val earned: List<Earned> by lazy {
        now.actionsInPlace.filter { it.gains.isNotEmpty() }.flatMap(::earnedBy) +
            now.kept.values.filter { it.id !in now.actions }
                .flatMap { k -> k.earned.map { (day, gain) -> Earned(k.id, k.name, day, gain, 1) } }
    }

    /** The coins that were earned from one day to another, both included, whatever they were spent on. */
    fun coins(from: LocalDate, to: LocalDate): Int = earned.sumOf { if (it.day in from..to) it.gain.coins * it.times else 0 }

    val balance: Int by lazy { earned.sumOf { it.gain.coins * it.times } - now.purchases.values.sumOf { it.price } }

    /** The total of each attribute from [from] on and until [to], by its id. */
    fun totals(from: LocalDate? = null, to: LocalDate? = null): Map<String, Int> {
        val totals = HashMap<String, Int>()
        for (e in earned) {
            if (from != null && e.day < from || to != null && e.day > to) continue
            for ((id, n) in e.gain.attributes) totals[id] = (totals[id] ?: 0) + n * e.times
        }
        return totals
    }

    /** Where an attribute comes from, with the actions that gave most first. */
    fun sources(attribute: String): List<Pair<String, Int>> = earned.groupBy { it.actionId }.values
        .map { list -> list.first().name to list.sumOf { (it.gain.attributes[attribute] ?: 0) * it.times } }
        .filter { it.second != 0 }.sortedWith(compareBy({ -it.second }, { it.first }))

    /** What has to stay if [action] is deleted. Null if it was never done and gave nothing. */
    fun toKeep(action: Action): Kept? {
        val wasDone = now.records.of(action.id).any { it.type == RecordType.DONE }
        val inPlace = now.actionsInPlace.firstOrNull { it.id == action.id } ?: action
        val byDay = if (action.gains.isEmpty()) emptyMap() else earnedBy(inPlace).groupBy { it.day }.mapValues { (_, list) ->
            Gain(
                attributes = list.flatMapTo(HashSet()) { it.gain.attributes.keys }
                    .associateWith { id -> list.sumOf { (it.gain.attributes[id] ?: 0) * it.times } }.filterValues { it != 0 },
                coins = list.sumOf { it.gain.coins * it.times },
            )
        }.filterValues { !it.isEmpty }
        if (byDay.isEmpty() && !wasDone) return null
        val area = now.placesAbove(action.place).firstOrNull { it is Area }
        return Kept(action.id, if (byDay.isEmpty()) "" else action.name, byDay, !action.isRoutine, action.minutes, area?.id, action.importance)
    }

    private fun earnedBy(action: Action): List<Earned> {
        val records = now.records.of(action.id)
        val found = ArrayList<Earned>()
        fun add(day: LocalDate, times: Int, onlyPenalty: Boolean = false) {
            val gain = action.gains.at(day) ?: return
            if (!gain.isEmpty && (!onlyPenalty || gain.penalty)) found += Earned(action.id, action.name, day, gain, times)
        }
        if (action.routineFor(today)?.direction == Direction.AVOID) {
            records.filter { it.type == RecordType.HAPPENED }.forEach { add(it.day, -1) }
            for ((o, result) in results(action)) if (result == Result.FULFILLED) add(o.end, 1)
            return found
        }
        val done = records.filter { it.type == RecordType.DONE }
        // Marking it on both phones counts once.
        if (action.isRoutine) done.distinctBy { it.occasion to it.day }.forEach { add(it.day, 1) }
        else done.minByOrNull { it.day }?.let { add(it.day, 1) }

        if (now.settings.penalties) missed(action, done).forEach { add(it, -1, onlyPenalty = true) }
        return found
    }

    /** The days on which something was missed. What waits is missed once, however long it waits. */
    private fun missed(action: Action, done: List<Record>): List<LocalDate> {
        val records = now.records.of(action.id)
        if (!action.isRoutine) {
            val due = action.due ?: return emptyList()
            val excused = records.any { it.type == RecordType.POSTPONED && it.day <= due || it.type == RecordType.SKIPPED && it.day <= due } ||
                action.statusAt(due) != Status.ACTIVE || now.days[due.toString()]?.advanced?.get(action.id) == true ||
                action.importance != Importance.ESSENTIAL && now.days[due.toString()]?.minimum == true
            return if (due < today && !excused && done.none { it.day <= due }) listOf(due) else emptyList()
        }
        val waits = action.routineFor(today)?.ifMissed == IfMissed.WAITS
        val doneDays = now.records.doneDays(action.id)
        val postponed = records.filter { it.type == RecordType.POSTPONED }
        var isWaiting = false
        val days = ArrayList<LocalDate>()
        for ((o, result) in results(action)) {
            val isPostponed = postponed.any { it.occasion == o.start && it.day <= o.end }
            val isLate = doneDays[o.start].orEmpty().count { it <= o.end } < o.times
            val isMissed = !isPostponed && !o.excused && if (waits) isLate && result != Result.NEUTRAL else result == Result.MISSED
            if (isMissed && !(waits && isWaiting)) days += o.end
            isWaiting = waits && (isMissed || isWaiting && result == Result.MISSED)
        }
        return days
    }

    /** From the first day on which it could give something. */
    private fun results(action: Action): List<Pair<Occasion, Result>> =
        now.agenda.results(action, action.gains.keys.min(), today.minusDays(1), today)
}
