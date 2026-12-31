// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Edition
import gtd.core.Entity
import gtd.core.Goal
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/**
 * Addresses that open something of the app from a note or from another app:
 *
 *     urdimbre://today, urdimbre://next, urdimbre://areas, urdimbre://review
 *     urdimbre://capture?text=Buy%20milk
 *     urdimbre://action/<id>, urdimbre://place/<id>, urdimbre://goal/<id>
 *
 * And to do something:
 *
 *     urdimbre://new?text=Buy%20milk&due=2027-01-31&time=18:00
 *     urdimbre://done/<id of an action>
 *
 * Anybody can write one, so none of them changes or saves anything until the person says yes.
 */
val LINK_SCHEME get() = Edition.linkScheme

fun linkTo(entity: Entity): String {
    val what = when (entity) {
        is Action -> "action"
        is Goal -> "goal"
        else -> "place"
    }
    return "$LINK_SCHEME://$what/${entity.id}"
}

/** What a link asks to do. */
sealed interface AskedByLink {
    data class New(val text: String, val due: LocalDate?, val time: LocalTime?) : AskedByLink
    data class Done(val id: String) : AskedByLink
}

/** What does not fit here was not written to be read before saying yes. */
private const val MAX_ASKED = 2_000

/** Goes where a link says. What it names may be gone; then its screen goes back by itself. [read] gives what comes after the «?». */
fun Navigator.follow(what: String?, id: String?, read: (String) -> String? = { null }) {
    val tab = Tab.entries.firstOrNull { it.name.equals(what, ignoreCase = true) }
    when {
        tab != null -> open(tab)
        what == "areas" -> open(Route.Areas)
        what == "capture" -> open(Route.Capture(fromOutside = true))
        what == "new" -> read("text")?.trim()?.take(MAX_ASKED)?.ifEmpty { null }?.let { text ->
            val due = read("due")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it.year in 2000..2200 }
            asked = AskedByLink.New(text, due, if (due == null) null else read("time")?.let { runCatching { LocalTime.parse(it) }.getOrNull() })
        }
        id.isNullOrEmpty() -> Unit
        what == "done" -> asked = AskedByLink.Done(id)
        what == "action" -> open(Route.EditAction(id))
        what == "place" -> open(Route.ShowPlace(id))
        what == "goal" -> open(Route.ShowGoal(id))
    }
}

/** Asks whether to do what a link says, because whoever wrote it may not be the person. */
@Composable
internal fun ConfirmAsked(ui: Ui, asked: AskedByLink) {
    val store = ui.store
    val close = { ui.nav.asked = null }
    val pending = (asked as? AskedByLink.Done)?.let { store.data.agenda.toDo(store.today, it.id) }
    if (asked is AskedByLink.Done && pending == null) return Notice(
        t("No se puede marcar", "It cannot be marked"),
        t("Esa acción ya está hecha, no toca hoy o no existe.", "That action is already done, is not for today or does not exist."), close,
    )
    // It can appear under the finger.
    var isSeen by remember(asked) { mutableStateOf(false) }
    LaunchedEffect(asked) {
        delay(SEEN_MILLIS)
        isSeen = true
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (asked is AskedByLink.New) t("¿Añadir esto?", "Add this?") else t("¿Marcar como hecha?", "Mark as done?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (asked is AskedByLink.New) asked.text else pending!!.action.name, style = MaterialTheme.typography.bodyLarge)
                (asked as? AskedByLink.New)?.due?.let { due ->
                    Text(listOfNotNull("${shortDate(due)}, ${due.year}", asked.time?.let(::shortTime)).joinToString(" · "), Modifier.padding(top = 8.dp))
                }
                Text(
                    t("Lo pide un enlace u otra app.", "A link or another app asks for it."), Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton({
                close()
                if (asked is AskedByLink.New) {
                    // What was being written is another thing, and stays.
                    val draft = store.draft
                    if (store.capture(asked.text, due = asked.due, time = asked.time)) ui.say(t("Añadido. Está en la bandeja.", "Added. It is in the inbox."))
                    store.draft = draft
                } else {
                    store.show(store.today)
                    ui.touch(pending!!)
                }
            }, enabled = isSeen) { Text(if (asked is AskedByLink.New) t("Añadir", "Add") else t("Hecho", "Done")) }
        },
        dismissButton = { TextButton(close) { Text(t("Cancelar", "Cancel")) } },
    )
}

/** Copies the link to [entity], to paste it in a note. */
fun Ui.copyLink(entity: Entity) {
    platform.copy(linkTo(entity))
    say(t("Enlace copiado", "Link copied"))
}
