// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/** Notes something without asking anything. Leaving without saving keeps the text for next time. */
@Composable
fun CaptureScreen(store: AppStore, onClose: () -> Unit) {
    val draft = store.data.draft
    var text by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Texts.CAPTURE, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            IconButton(onClose, Modifier.semantics { contentDescription = Texts.CLOSE }) { CloseIcon() }
        }
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                store.keepDraft(it.text)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).focusRequester(focus),
            placeholder = { Text(Texts.CAPTURE_HINT) },
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        val canSave = text.text.isNotBlank()
        Button(
            onClick = {
                store.capture(text.text)
                onClose()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = canSave,
            shape = MaterialTheme.shapes.medium,
        ) { Text(Texts.SAVE) }
        TextButton(
            onClick = {
                store.capture(text.text)
                text = TextFieldValue("")
                focus.requestFocus()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = canSave,
        ) { Text(Texts.SAVE_AND_ANOTHER) }
    }
}
