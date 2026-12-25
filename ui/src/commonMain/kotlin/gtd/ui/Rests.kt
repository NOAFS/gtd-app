// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Rest
import gtd.core.RestChoice
import gtd.core.Settings
import gtd.core.Timeline
import gtd.core.at
import gtd.core.tree
import kotlinx.datetime.LocalDate

/** A rest: what it pauses, from [from] until the day before [back]. */
data class Resting(val choice: RestChoice, val from: LocalDate, val back: LocalDate?, val reason: String)

/**
 * From [from] until the day before [back], only what [rest] says is asked for, without the areas and
 * tags in [also]. What there was outside those days stays, except for [instead], which this one replaces.
 */
fun AppStore.rest(
    rest: Rest,
    back: LocalDate,
    from: LocalDate = today,
    reason: String = "",
    also: Set<String> = emptySet(),
    instead: Resting? = null,
): Undo {
    require(from < back) { "A rest needs at least one day" }
    val choice = RestChoice(rest, if (rest == Rest.EVERYTHING) emptySet() else also)
    val settings = data.settings.let { if (instead == null) it else it.without(instead) }
    return save(
        settings.copy(
            rests = settings.rests.during(from, back, choice.rest, Rest.NONE),
            restReasons = settings.restReasons.during(from, back, reason, ""),
            restPauses = settings.restPauses.during(from, back, choice.also, emptySet()),
            restChoices = if (reason.isBlank()) settings.restChoices else settings.restChoices + (reason to choice),
        ),
    )
}

private fun <T> Timeline<T>.during(from: LocalDate, back: LocalDate, value: T, none: T) =
    filterKeys { it < from || it > back } + mapOf(from to value, back to (at(back) ?: none))

private fun Settings.without(rest: Resting): Settings {
    fun <T> Timeline<T>.without(none: T) = filterKeys { it < rest.from || rest.back != null && it >= rest.back } + (rest.from to none)
    return copy(rests = rests.without(Rest.NONE), restReasons = restReasons.without(""), restPauses = restPauses.without(emptySet()))
}

fun AppStore.endRest(): Undo {
    fun <T> Timeline<T>.ended(none: T) = filterKeys { it < today } + (today to none)
    val settings = data.settings
    return save(
        settings.copy(
            rests = settings.rests.ended(Rest.NONE), restReasons = settings.restReasons.ended(""), restPauses = settings.restPauses.ended(emptySet()),
        ),
    )
}

/** The reasons that the person has given before, the last ones first. */
val AppStore.pastRestReasons: List<String>
    get() = (data.settings.restReasons.entries.sortedByDescending { it.key }.map { it.value } + data.settings.restChoices.keys.sorted())
        .filter { it.isNotBlank() }.distinct()

/** The rest under way. */
val AppStore.resting: Resting? get() {
    val settings = data.settings
    val rest = settings.rests.at(today)?.takeIf { it != Rest.NONE } ?: return null
    return Resting(
        RestChoice(rest, settings.restPauses.at(today).orEmpty()),
        settings.rests.keys.filter { it <= today }.max(),
        settings.rests.keys.filter { it > today }.minOrNull(),
        settings.restReasons.at(today).orEmpty(),
    )
}

/** The areas and tags that a rest can pause, by their id, with their names and how deep they are. */
internal fun AppStore.pausable(): List<Triple<String, String, Int>> =
    data.tree(withProjects = false).filter { it.place.id in data.areas }.map { Triple(it.place.id, it.place.name, it.depth) } +
        data.tags.values.sortedBy { it.name.lowercase() }.map { Triple(it.id, "#${it.name}", 0) }

/** The names of those that still exist. */
internal fun AppStore.namesOf(paused: Set<String>): String =
    if (paused.isEmpty()) "" else pausable().filter { it.first in paused }.joinToString(", ") { it.second }

internal fun AppStore.describe(choice: RestChoice): String {
    val names = namesOf(choice.also)
    return when {
        choice.rest == Rest.EVERYTHING -> t("Todo en pausa", "Everything paused")
        choice.rest == Rest.CHOSEN -> t("En pausa: ", "Paused: ") + names.ifEmpty { t("nada", "nothing") }
        names.isEmpty() -> t("Solo lo esencial", "Only the essential")
        else -> t("Solo lo esencial, menos $names", "Only the essential, except $names")
    }
}
