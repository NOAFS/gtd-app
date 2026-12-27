// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a game connected on the same phone can read: how much was done each day, and nothing of what it was.
 * Its format is explained in docs/game.md: names and meanings must not change, but new ones can be added.
 */
@Serializable
data class GameDays(
    val format: String = FORMAT,
    /** The day it is for the app, which does not change at midnight. */
    val today: LocalDate,
    val levels: List<GameLevel>,
    /** The oldest first. */
    val days: List<GameDay>,
) {
    fun text(): String = json.encodeToString(serializer(), this)

    companion object {
        const val FORMAT = "urdimbre game days 1"
        const val MOST_DAYS = 30

        private val json = Json { encodeDefaults = true }
    }
}

@Serializable
data class GameLevel(val id: String, val name: String)

@Serializable
data class GameDay(
    val day: LocalDate,
    /** Whether the day had ended. */
    val complete: Boolean,
    val resting: Boolean,
    /** When something of this day changed for the last time, in universal time. */
    val updated: String = "",
    /** By the id of each [GameLevel]. */
    val counts: Map<String, GameCount>,
)

@Serializable
data class GameCount(val planned: Int, val done: Int)

/** Never change them: the game knows the levels by them, whatever name the person gives them. */
val Importance.gameId: String
    get() = when (this) {
        Importance.ESSENTIAL -> "essential"
        Importance.IMPORTANT -> "important"
        Importance.IMPROVEMENT -> "improvement"
    }

/**
 * The last [count] days, with [today]. Each thing counts once: on the day it was done or, if it was not,
 * on the last day it could be. What is to be avoided does not count, because there is nothing to do.
 */
fun Snapshot.gameDays(today: LocalDate, count: Int = GameDays.MOST_DAYS): List<GameDay> {
    val from = today.minusDays(count - 1)
    val done = HashMap<Pair<LocalDate, Importance>, Int>()
    val missing = HashMap<Pair<LocalDate, Importance>, Int>()
    fun HashMap<Pair<LocalDate, Importance>, Int>.add(day: LocalDate, action: Action) {
        if (day in from..today) this[day to action.importance] = (this[day to action.importance] ?: 0) + 1
    }
    for (action in actionsInPlace) {
        val marks = records.of(action.id).filter { it.type == RecordType.DONE }
        // Marked twice for the same, also from two phones, it was done once.
        val times = if (action.isRoutine) marks.distinctBy { it.day to it.occasion }.map { it.day } else listOfNotNull(marks.minOfOrNull { it.day })
        times.forEach { done.add(it, action) }
        agenda.notDone(action, from, today).forEach { missing.add(it, action) }
    }
    return List(count) { from.plusDays(it) }.map { day ->
        GameDay(
            day = day,
            complete = day < today,
            resting = settings.rests.at(day).let { it != null && it != Rest.NONE },
            counts = Importance.entries.associate { level ->
                val did = done[day to level] ?: 0
                level.gameId to GameCount(planned = did + (missing[day to level] ?: 0), done = did)
            },
        )
    }
}

/** What the game tells about itself, to be shown. All of it can be missing. */
@Serializable
data class GameState(val hero: GameHero? = null, val village: GameVillage? = null, val updated: String? = null) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** What another app wrote, so nothing in it is taken for granted. Throws if it is not a state of a known format. */
        fun read(text: String): GameState {
            val format = json.decodeFromString(Header.serializer(), text).format
            require(format == FORMAT) { "Unknown format" }
            val state = json.decodeFromString(serializer(), text)
            return GameState(
                state.hero?.run { GameHero(name?.let(::short), level?.takeIf { it >= 0 }, progress?.takeIf { it in 0.0..1.0 }) },
                state.village?.run { GameVillage(name?.let(::short), level?.takeIf { it >= 0 }, buildings?.takeIf { it >= 0 }) },
                state.updated?.let(::short),
            )
        }

        private fun short(text: String) = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(60)

        const val FORMAT = "urdimbre game state 1"
    }

    @Serializable
    private data class Header(val format: String)
}

/** [progress] is how much of the way to the next level is done, from 0 to 1. */
@Serializable
data class GameHero(val name: String? = null, val level: Int? = null, val progress: Double? = null)

@Serializable
data class GameVillage(val name: String? = null, val level: Int? = null, val buildings: Int? = null)
