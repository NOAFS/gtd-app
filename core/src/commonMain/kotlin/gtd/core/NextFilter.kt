// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot

/** What is left of Next when there is little time, or one is somewhere. */
data class NextFilter(
    /** At most, and what has no estimate does not fit. */
    val minutes: Int? = null,
    /** Having one of these tags is enough. With none, all of them are fine. */
    val shown: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    /** The place, or one above it. */
    val place: String? = null,
)

fun Snapshot.fits(action: Action, filter: NextFilter): Boolean =
    (filter.minutes == null || action.minutes?.let { it <= filter.minutes } == true) &&
        (filter.shown.isEmpty() || filter.shown.any { action.tags[it] == true }) &&
        filter.hidden.none { action.tags[it] == true } &&
        (filter.place == null || placesAbove(action.place).any { it.id == filter.place })
