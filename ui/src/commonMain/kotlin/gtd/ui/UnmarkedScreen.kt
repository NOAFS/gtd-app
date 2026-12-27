// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Unmarked
import kotlinx.datetime.LocalDate

/** What was marked here, with how to take it back. It stays in its place, so that nothing moves under the finger. */
private class Marked(val item: Unmarked, val undo: Undo)

private val Unmarked.key get() = "${pending.action.id} ${pending.occasion?.start}"

/**
 * Asks whether what ended the days before was done. Going back is also an answer: whatever is left
 * stays as it was, and is not asked about again.
 */
@Composable
internal fun UnmarkedScreen(ui: Ui) {
    val store = ui.store
    val from = remember { store.askFrom() }
    val marked = remember { mutableStateMapOf<String, Marked>() }
    var choosingDay by remember { mutableStateOf<Unmarked?>(null) }
    var closed by remember { mutableStateOf<Set<LocalDate>?>(null) }

    DisposableEffect(ui) {
        ui.nav.askBeforeLeaving = {
            store.finishAsking()
            ui.nav.leave()
        }
        onDispose { ui.nav.askBeforeLeaving = null }
    }

    fun mark(item: Unmarked, day: LocalDate) {
        fun done(measures: Map<String, Int>, note: String) {
            val gain = store.gainOf(item.pending, day)
            val undo = store.complete(item.pending, day = day, measures = measures, note = note)
            ui.withdrawUndo()
            if (gain.isNotEmpty()) ui.say(gain)
            val before = marked[item.key]?.undo
            marked[item.key] = Marked(item) {
                undo()
                before?.invoke()
            }
        }
        if (item.pending.action.measuresAsked.isEmpty()) done(emptyMap(), "")
        else ui.noting = Noting(item.pending.action, onSave = ::done)
    }

    val left = remember(store.data, store.today) { store.unmarkedSince(from) }
    val leftKeys = left.mapTo(HashSet()) { it.key }
    val all = (left + marked.values.map { it.item }.filter { it.key !in leftKeys }).sortedWith(
        compareByDescending<Unmarked> { it.last }.thenBy { it.pending.action.importance }.thenBy { it.pending.action.order }
            .thenBy { it.pending.action.created }.thenBy { it.pending.action.id },
    ).groupBy { it.last }
    // After some days away, a long list would only weigh: the latest day is enough to begin with.
    val closedNow = closed ?: all.keys.drop(1).toSet()
    val stillOpen = remember(store.data, store.today) { store.data.agenda.today(store.today).pending.mapTo(HashSet()) { "${it.action.id} ${it.occasion?.start}" } }

    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("¿Hiciste algo de esto?", "Did you do any of this?"))
        Blocks(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            if (all.isEmpty()) Empty(t("Ya está todo anotado", "Everything is already noted"))
            else Hint(
                t(
                    "Toca lo que hiciste y contará en su día. Lo demás se queda como está.",
                    "Touch what you did and it will count on its day. The rest stays as it is.",
                ),
            )
            for ((day, items) in all) {
                val isOpen = day !in closedNow
                val title = relativeDate(day, store.today).takeIf { day == all.keys.first() && it == t("ayer", "yesterday") } ?: longDate(day)
                GroupHeader(title.replaceFirstChar { it.uppercase() }, null, isOpen, onClick = if (all.size == 1) null else ({ closed = if (isOpen) closedNow + day else closedNow - day }))
                if (isOpen) for (item in items) key(item.key) {
                    val isDone = item.key !in leftKeys
                    ActionRow(
                        titleOf(item.pending.action, item.pending.variant), noteOf(item, isDone, item.key in stillOpen), isDone,
                        onClick = {
                            when {
                                isDone -> {
                                    ui.withdrawUndo()
                                    marked.remove(item.key)?.undo?.invoke()
                                }
                                item.days.size == 1 -> mark(item, item.days.single())
                                else -> choosingDay = item
                            }
                        },
                    )
                }
            }
        }
        MainButton(t("Listo", "Done")) { ui.nav.back() }
    }

    choosingDay?.let { item ->
        ListDialog(t("¿Qué día?", "Which day?"), { choosingDay = null }) {
            for (day in item.days) OptionRow(longDate(day).replaceFirstChar { it.uppercase() }) {
                choosingDay = null
                mark(item, day)
            }
        }
    }
}

private fun noteOf(item: Unmarked, isDone: Boolean, isStillOpen: Boolean): String? {
    val p = item.pending
    val times = p.occasion?.times ?: 1
    val first = p.occasion?.start?.takeIf { item.days.size > 1 || times > 1 }
    return listOfNotNull(
        first?.let { t("del ${shortDate(it)} al ${shortDate(item.last)}", "from ${shortDate(it)} to ${shortDate(item.last)}") },
        t("${p.doneTimes} de $times veces", "${p.doneTimes} of $times times").takeIf { times > 1 && !isDone },
        p.action.quantity?.let { amount(it, p.action.unit) },
        t("sigue en Hoy", "still in Today").takeIf { isStillOpen && !isDone },
    ).joinToString(" · ").ifEmpty { null }
}
