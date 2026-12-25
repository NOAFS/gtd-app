// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Rest
import gtd.core.Timeline
import gtd.core.at
import kotlinx.datetime.LocalDate

/** From [from] until the day before [back], only what [rest] says is asked for. What there was outside those days stays. */
fun AppStore.rest(rest: Rest, back: LocalDate, from: LocalDate = today, reason: String = ""): Undo {
    require(from < back) { "A rest needs at least one day" }
    fun <T> Timeline<T>.during(value: T, none: T) =
        filterKeys { it < from || it > back } + mapOf(from to value, back to (at(back) ?: none))
    val settings = data.settings
    return save(settings.copy(rests = settings.rests.during(rest, Rest.NONE), restReasons = settings.restReasons.during(reason, "")))
}

fun AppStore.endRest(): Undo = save(
    data.settings.copy(
        rests = data.settings.rests.filterKeys { it < today } + (today to Rest.NONE),
        restReasons = data.settings.restReasons.filterKeys { it < today } + (today to ""),
    ),
)

val AppStore.restReason: String get() = data.settings.restReasons.at(today).orEmpty()

/** The reasons that the person has given before, the last ones first. */
val AppStore.pastRestReasons: List<String>
    get() = data.settings.restReasons.entries.sortedByDescending { it.key }.map { it.value }.filter { it.isNotBlank() }.distinct()

/** The rest under way, with the day it ends. */
val AppStore.resting: Pair<Rest, LocalDate?>? get() {
    val rests = data.settings.rests
    val now = rests.at(today)?.takeIf { it != Rest.NONE } ?: return null
    return now to rests.keys.filter { it > today }.minOrNull()
}
