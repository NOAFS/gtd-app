// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Decides what each captured note is, one at a time. */
@Composable
fun InboxScreen(store: AppStore, offerUndo: OfferUndo) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
        ScreenTitle(Texts.INBOX)
        val capture = store.data.captures.firstOrNull()
        if (capture == null) {
            Empty(Texts.INBOX_EMPTY, Texts.INBOX_EMPTY_HELP)
            return@Column
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Text(Texts.left(store.data.captures.size), style = MaterialTheme.typography.bodyMedium, color = quiet)
            Text(
                capture.text,
                Modifier.padding(top = 4.dp, bottom = 16.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(Texts.WHAT_IS_IT, style = MaterialTheme.typography.bodyMedium, color = quiet)
            val answers = listOf(
                Clarified.ACTION to Texts.AN_ACTION,
                Clarified.SOMEDAY to Texts.SOMEDAY,
                Clarified.ALREADY_DONE to Texts.ALREADY_DONE,
                Clarified.DISCARDED to Texts.DISCARD,
            )
            for ((answer, text) in answers) {
                OutlinedButton(
                    onClick = {
                        val undo = store.clarify(capture, answer)
                        offerUndo("$text: ${capture.text}", undo)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = MaterialTheme.shapes.medium,
                ) { Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge) }
            }
            Text(
                Texts.LATER_KINDS,
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = quiet,
            )
        }
    }
}
