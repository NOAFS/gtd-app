// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Pending

/** What can be done at any moment, for when there is some time to spare. */
@Composable
fun NextScreen(store: AppStore, offerUndo: OfferUndo) {
    val next = remember(store.data, store.today) { store.agenda.next(store.today) }
    var options by remember { mutableStateOf<Action?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "title") { ScreenTitle(Texts.NEXT) }
        if (next.isEmpty()) item(key = "empty") { Empty(Texts.NOTHING_NEXT, Texts.NOTHING_NEXT_HELP) }
        items(next, key = { it.id }) { action ->
            ActionRow(
                action.name, action.minutes?.let(Texts::minutes), done = false,
                onClick = {
                    val record = store.complete(action)
                    offerUndo(Texts.done(action.name)) { store.undo(action.id, setOf(record.id)) }
                },
                onLongClick = { options = action },
            )
        }
    }
    options?.let { OptionsSheet(store, Pending(it, null), offerUndo, onClose = { options = null }) }
}
