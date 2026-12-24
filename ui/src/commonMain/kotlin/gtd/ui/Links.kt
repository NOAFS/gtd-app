// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Action
import gtd.core.Entity
import gtd.core.Goal

/**
 * Addresses that open something of the app from a note or from another app:
 *
 *     urdimbre://today, urdimbre://next, urdimbre://areas, urdimbre://review
 *     urdimbre://capture?text=Buy%20milk
 *     urdimbre://action/<id>, urdimbre://place/<id>, urdimbre://goal/<id>
 *
 * Anybody can write one, so they only show things: none of them changes or saves anything.
 */
const val LINK_SCHEME = "urdimbre"

fun linkTo(entity: Entity): String {
    val what = when (entity) {
        is Action -> "action"
        is Goal -> "goal"
        else -> "place"
    }
    return "$LINK_SCHEME://$what/${entity.id}"
}

/** Goes where a link says. What it names may be gone; then its screen goes back by itself. */
fun Navigator.follow(what: String?, id: String?) {
    val tab = Tab.entries.firstOrNull { it.name.equals(what, ignoreCase = true) }
    when {
        tab != null -> open(tab)
        what == "capture" -> open(Route.Capture(fromOutside = true))
        id.isNullOrEmpty() -> Unit
        what == "action" -> open(Route.EditAction(id))
        what == "place" -> open(Route.ShowPlace(id))
        what == "goal" -> open(Route.ShowGoal(id))
    }
}

/** Copies the link to [entity], to paste it in a note. */
fun Ui.copyLink(entity: Entity) {
    platform.copy(linkTo(entity))
    say(t("Enlace copiado", "Link copied"))
}
