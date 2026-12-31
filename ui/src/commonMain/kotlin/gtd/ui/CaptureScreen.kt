// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import gtd.core.Origin
import gtd.core.similar
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private data object Other

/** Notes something without asking anything: the date is only for whoever knows it already. Leaving without saving keeps the text for next time. */
@Composable
fun CaptureScreen(ui: Ui) {
    val store = ui.store
    var text by remember(store.arrivals) { store.draft.let { mutableStateOf(TextFieldValue(it, TextRange(it.length))) } }
    val aside = remember { ui.dateAside.also { ui.dateAside = null to null } }
    var due by remember { mutableStateOf(aside.first ?: ui.nav.calendarDay?.takeIf { it > store.today }) }
    var time by remember { mutableStateOf(aside.second) }
    var tags by remember { mutableStateOf(ui.tagsAside.also { ui.tagsAside = emptySet() }) }
    var isChoosing by remember { mutableStateOf(false) }
    var isChoosingTime by remember { mutableStateOf(false) }
    val tomorrow = store.today.plus(1, DateTimeUnit.DAY)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val origin = if ((ui.nav.route as? Route.Capture)?.fromOutside == true) Origin.WIDGET else Origin.APP

    val canSave = text.text.isNotBlank()
    // A key that is held down repeats before the screen has gone.
    var isSaved by remember { mutableStateOf(false) }
    fun save() {
        // Looked at now: the last letter and the keys that save can come before the button has been drawn again.
        if (isSaved || text.text.isBlank() || !store.capture(text.text, origin, due, time, tags)) return
        isSaved = true
        ui.nav.back()
    }
    // On the whole screen, because choosing a date takes the keyboard away from the text.
    val saveWithKeys = Modifier.onPreviewKeyEvent {
        val isSaving = it.isCtrlPressed && it.key == Key.Enter
        if (isSaving && it.type == KeyEventType.KeyDown) save()
        isSaving
    }

    Column(Modifier.fillMaxSize().then(saveWithKeys).imePadding().verticalScroll(rememberScrollState())) {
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
        Choices(
            listOf(null to t("Sin fecha", "No date"), store.today to t("Hoy", "Today"), tomorrow to t("Mañana", "Tomorrow")) +
                (Other to (due?.takeIf { it > tomorrow }?.let { relativeDate(it, store.today) } ?: t("Otra", "Other"))),
            { it == due || it == Other && due != null && due!! > tomorrow },
        ) {
            if (it == Other) isChoosing = true else due = it as LocalDate?
            if (due == null) time = null
        }
        if (isChoosing) DateDialog(due, first = store.today, onClose = { isChoosing = false }) { due = it }
        ValueRow(t("Hora", "Time of day"), time?.let(::shortTime) ?: t("Sin hora", "None")) { isChoosingTime = true }
        if (isChoosingTime) TimeDialog(time, { isChoosingTime = false }) {
            time = it
            // A time says that there is a day: the next one in which it comes.
            if (it != null && due == null) due = if (store.isStillToCome(it)) store.today else tomorrow
        }
        MainButton(t("Guardar", "Save"), canSave, ::save)
        TextButton(
            {
                if (store.capture(text.text, origin, due, time, tags)) {
                    text = TextFieldValue("")
                    due = null
                    time = null
                    tags = emptySet()
                }
                focus.requestFocus()
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 48.dp),
            enabled = canSave,
        ) { Text(t("Guardar y escribir otra", "Save and write another")) }
        // Below the buttons, which stay at hand however many there are.
        val all = remember(store.data) { store.data.tags.values.sortedBy { it.name.lowercase() } }
        if (all.isNotEmpty()) {
            GroupHeader(t("Etiquetas", "Tags"), null)
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tag in all) FilterChip(tag.id in tags, { tags = if (tag.id in tags) tags - tag.id else tags + tag.id }, { Text(tag.name) })
            }
        }
        // At the end, so that the buttons do not move while writing.
        val similar = remember(text.text, store.data) { store.data.similar(text.text) }
        if (similar.isNotEmpty()) GroupHeader(t("Ya tienes algo parecido", "You already have something similar"), null)
        similar.forEachIndexed { i, entity ->
            InBlock(i == 0, i == similar.lastIndex) { FoundRow(ui, entity) {
                ui.dateAside = due to time
                ui.tagsAside = tags
            } }
        }
    }
}
