// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import gtd.core.Origin

/** Notes something without asking anything. Leaving without saving keeps the text for next time. */
@Composable
fun CaptureScreen(ui: Ui) {
    val store = ui.store
    var text by remember(store.arrivals) { store.draft.let { mutableStateOf(TextFieldValue(it, TextRange(it.length))) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val origin = if ((ui.nav.route as? Route.Capture)?.fromOutside == true) Origin.WIDGET else Origin.APP

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        TopBar(ui, t("Capturar", "Capture"))
        OutlinedTextField(
            text,
            {
                // When it closes, the keyboard repeats what was there, which may have just been saved.
                if (it.text != text.text) store.draft = it.text
                text = it
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 120.dp)
                .focusRequester(focus),
            placeholder = { Text(t("¿Qué tienes en la cabeza?", "What is on your mind?")) },
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        val canSave = text.text.isNotBlank()
        MainButton(t("Guardar", "Save"), canSave) {
            if (store.capture(text.text, origin)) ui.nav.back()
        }
        TextButton(
            {
                if (store.capture(text.text, origin)) text = TextFieldValue("")
                focus.requestFocus()
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 48.dp),
            enabled = canSave,
        ) { Text(t("Guardar y escribir otra", "Save and write another")) }
    }
}
