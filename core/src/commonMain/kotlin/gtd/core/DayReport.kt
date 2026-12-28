// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the person lets out in a [DayReport]. The most personal things are left out unless asked for. */
@Serializable
data class DaySharing(
    /** Areas of which nothing is said. */
    val privateAreas: Set<String> = emptySet(),
    val withMeasures: Boolean = false,
    /** What was written when doing something. */
    val withNotes: Boolean = false,
    /** Why the person rests. */
    val withReasons: Boolean = false,
)

/** How the person wants the files of the days: in which [folder] of the server, how many of them with today, and what for whom. */
@Serializable
data class DaysChoice(val sharing: DaySharing = DaySharing(), val folder: String, val days: Int = 8, val isEncrypted: Boolean = true)

/**
 * What a day was like, for other programs to read. Its format is explained in docs/days.md: names
 * and meanings must not change, but new ones can be added.
 */
@Serializable
data class DayReport(
    val format: String = FORMAT,
    val day: LocalDate,
    /** Whether the day had ended when it was written. Until then, what is missing may still be done. */
    val complete: Boolean,
    val rest: DayRest? = null,
    @SerialName("minimum_day") val minimumDay: Boolean = false,
    @SerialName("task_of_the_day") val taskOfTheDay: DayTask? = null,
    /** The one that the app offers, while the day lasts and none has been chosen. */
    @SerialName("offered_task") val offeredTask: DayOffer? = null,
    val routines: List<DayRoutine> = emptyList(),
    /** One-off actions done that day. */
    val done: List<DayAction> = emptyList(),
    val avoid: List<DayAvoided> = emptyList(),
) {
    fun text(): String = json.encodeToString(serializer(), this)

    companion object {
        const val FORMAT = "urdimbre day 1"

        @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
        private val json = Json { prettyPrint = true; encodeDefaults = true; explicitNulls = false }
    }
}

/** [paused] is `everything`, `all_but_essential` or `chosen`. [alsoPaused] has the names of the areas and tags chosen. */
@Serializable
data class DayRest(val paused: String, val reason: String? = null, @SerialName("also_paused") val alsoPaused: List<String> = emptyList())

/** [advanced] says that it was worked on, without finishing it. */
@Serializable
data class DayTask(val id: String, val name: String, val done: Boolean, val advanced: Boolean)

@Serializable
data class DayOffer(val id: String, val name: String)

@Serializable
data class DayRoutine(
    val id: String,
    val name: String,
    val area: String? = null,
    val tags: List<String> = emptyList(),
    /** The days on which it could be done. Without them, it comes back some time after the last. */
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val result: DayResult,
    /** How many times it had to be done between those days. */
    val times: Int = 1,
    val marks: List<DayMark> = emptyList(),
)

@Serializable
enum class DayResult {
    @SerialName("done") DONE,
    @SerialName("missed") MISSED,
    /** It did not count: it was skipped, or paused or changed for a part of the time. */
    @SerialName("left_out") LEFT_OUT,
    @SerialName("open") OPEN,
}

@Serializable
data class DayAction(val id: String, val name: String, val area: String? = null, val tags: List<String> = emptyList(), val mark: DayMark)

/** [at] is when it was marked, in universal time, which can be later than [day]. */
@Serializable
data class DayMark(
    val day: LocalDate,
    val at: String? = null,
    val variant: String? = null,
    val measures: List<DayMeasure> = emptyList(),
    val note: String? = null,
)

/** [from] and [to] are those of a scale. Any other number has none, and may have a [unit]. */
@Serializable
data class DayMeasure(
    val name: String,
    @Serializable(with = NumberSerializer::class) val value: Double,
    val from: Int? = null,
    val to: Int? = null,
    val unit: String? = null,
)

@Serializable
data class DayAvoided(val id: String, val name: String, val times: Int)

/** What [day] was like, seen from [today]. */
fun Snapshot.reportOf(day: LocalDate, today: LocalDate, sharing: DaySharing): DayReport {
    val isPrivate = HashMap<String?, Boolean>()
    val visible = actionsInPlace.filterNot { action -> isPrivate.getOrPut(action.place) { idsAbove(action.place).any { it in sharing.privateAreas } } }
        .sortedWith(compareBy({ it.order }, { it.created }, { it.id }))
    val choice = days[day.toString()]

    fun areaOf(action: Action) = placesAbove(action.place).filterIsInstance<Area>().firstOrNull()?.name
    fun tagsOf(action: Action) = action.tags.filterValues { it }.keys.mapNotNull { tags[it]?.name }.sorted()

    fun mark(action: Action, record: Record) = DayMark(
        day = record.day,
        at = record.sequence.takeIf { it > 0 }?.let { Instant.fromEpochSeconds(it / 1000).toString() },
        variant = record.variant,
        measures = if (!sharing.withMeasures) emptyList() else action.measures.entries
            .sortedWith(compareBy({ it.value.order }, { it.key }))
            .mapNotNull { (key, m) -> record.measures[key]?.let { value ->
                    if (m.isNumber) DayMeasure(m.title, value, unit = m.unit.ifBlank { null }) else DayMeasure(m.title, value, m.from, m.to)
                } },
        note = record.note.takeIf { sharing.withNotes && it.isNotBlank() },
    )

    /** Marking it twice on the same day counts once, and the last one holds. */
    fun marks(action: Action, which: (Record) -> Boolean) = records.of(action.id)
        .filter { it.type == RecordType.DONE && which(it) }.groupBy { it.day }.entries.sortedBy { it.key }.map { mark(action, it.value.last()) }

    fun routines(action: Action): List<DayRoutine> {
        fun routine(o: Occasion?, result: DayResult, marks: List<DayMark>) =
            DayRoutine(action.id, action.name, areaOf(action), tagsOf(action), o?.start, o?.end, result, o?.times ?: 1, marks)

        val occasions = agenda.occasionsOf(action, day, day)
        val asked = occasions.map { o ->
            val marks = marks(action) { it.occasion == o.start }
            val isSkipped = records.of(action.id).any { it.type == RecordType.SKIPPED && it.occasion == o.start }
            val ended = agenda.results(action, o.start, o.end, today).firstOrNull { it.first.start == o.start }?.second
            routine(
                o,
                when {
                    marks.size >= o.times -> DayResult.DONE
                    isSkipped || ended == Result.NEUTRAL -> DayResult.LEFT_OUT
                    ended == Result.MISSED -> DayResult.MISSED
                    else -> DayResult.OPEN
                },
                marks,
            )
        }
        // Done that day for another one: late, or something that is counted from the last time.
        val starts = occasions.mapTo(HashSet<LocalDate?>()) { it.start }
        val others = marks(action) { it.day == day && it.occasion !in starts }
        return if (others.isEmpty()) asked else asked + routine(null, DayResult.DONE, others)
    }

    val (toAvoid, toDo) = visible.partition { it.routineFor(day)?.direction == Direction.AVOID }
    val task = visible.firstOrNull { it.id == choice?.task }
    return DayReport(
        day = day,
        complete = today > day,
        rest = settings.rests.at(day)?.takeIf { it != Rest.NONE }?.let { rest ->
            DayRest(
                when (rest) {
                    Rest.EVERYTHING -> "everything"
                    Rest.CHOSEN -> "chosen"
                    else -> "all_but_essential"
                },
                settings.restReasons.at(day)?.takeIf { sharing.withReasons && it.isNotBlank() },
                settings.restPauses.at(day).orEmpty().filter { id -> idsAbove(id).none { it in sharing.privateAreas } }
                    .mapNotNull { areas[it]?.name ?: tags[it]?.name }.sorted(),
            )
        },
        minimumDay = choice?.minimum ?: false,
        taskOfTheDay = task?.let { t ->
            DayTask(t.id, t.name, records.of(t.id).any { it.type == RecordType.DONE && it.day == day }, choice?.advanced?.get(t.id) == true)
        },
        offeredTask = offeredTask(day)?.takeIf { day == today && choice?.task == null && visible.any { v -> v.id == it.id } }
            ?.let { DayOffer(it.id, it.name) },
        routines = toDo.filter { it.isRoutine }.flatMap(::routines),
        done = toDo.filter { !it.isRoutine }.flatMap { action ->
            marks(action) { it.day == day }.map { DayAction(action.id, action.name, areaOf(action), tagsOf(action), it) }
        },
        avoid = toAvoid.mapNotNull { action ->
            val times = records.of(action.id).count { it.type == RecordType.HAPPENED && it.day == day }
            DayAvoided(action.id, action.name, times).takeIf { times > 0 || action.occasions(day, day).isNotEmpty() }
        },
    )
}
