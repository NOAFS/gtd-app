// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Action
import gtd.core.Area
import gtd.core.Importance
import gtd.core.log.Snapshot
import gtd.core.tree

/** What the actions of Next are put together by. */
enum class Grouping { NONE, IMPORTANCE, AREA, TAG }

fun nameOf(grouping: Grouping) = when (grouping) {
    Grouping.NONE -> t("Sin agrupar", "Not grouped")
    Grouping.IMPORTANCE -> t("Por importancia", "By importance")
    Grouping.AREA -> t("Por área", "By area")
    Grouping.TAG -> t("Por etiqueta", "By tag")
}

/** Some actions seen together. [id] is what they share: an importance, an area, a tag or, if empty, nothing. */
class NextGroup(val id: String, val title: String, val actions: List<Action>)

/** Those with something to group by. Without areas or tags, there would be only one group. */
internal val Snapshot.groupings: List<Grouping>
    get() = Grouping.entries.filter { it != Grouping.AREA || areas.isNotEmpty() }.filter { it != Grouping.TAG || tags.isNotEmpty() }

internal fun Snapshot.areaOf(action: Action): Area? = placesAbove(action.place).firstNotNullOfOrNull { it as? Area }

/**
 * [actions] by what they share, each group in the order they came. An action with several tags is
 * in the group of each one, so that none hides it. With [onlyTags] there are no groups for others.
 */
internal fun AppStore.groupsOf(actions: List<Action>, grouping: Grouping, onlyTags: Set<String> = emptySet()): List<NextGroup> {
    val groups = when (grouping) {
        Grouping.NONE -> return listOf(NextGroup("", "", actions))
        Grouping.IMPORTANCE -> Importance.entries.map { one -> NextGroup(one.name, nameOf(one), actions.filter { it.importance == one }) }
        Grouping.AREA -> {
            val byArea = actions.groupBy { data.areaOf(it)?.id }
            data.tree(withProjects = false).map { NextGroup(it.place.id, pathOf(it.place as Area), byArea[it.place.id].orEmpty()) } +
                NextGroup("", t("Sin área", "No area"), byArea[null].orEmpty())
        }
        Grouping.TAG -> data.tags.values.filter { onlyTags.isEmpty() || it.id in onlyTags }.sortedBy { it.name.lowercase() }
            .map { tag -> NextGroup(tag.id, "#" + tag.name, actions.filter { it.tags[tag.id] == true }) } +
            NextGroup("", t("Sin etiqueta", "No tag"), actions.filter { a -> a.tags.none { it.value && it.key in data.tags } })
    }
    return groups.filter { it.actions.isNotEmpty() }
}

/** With the areas it is inside of, because two can have the same name. */
private fun AppStore.pathOf(area: Area) = data.placesAbove(area.id).reversed().joinToString(" · ", transform = ::nameOfPlace)
