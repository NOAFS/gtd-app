// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import gtd.core.Action
import gtd.core.Explained
import gtd.core.Measure
import gtd.core.measureOf
import gtd.core.orderAfter
import gtd.core.shortMeaning
import gtd.core.shortName
import gtd.core.withMeasure
import gtd.data.Database

/** What is being noted about [action], with what it had if it was already done. */
class Noting(
    val action: Action,
    val measures: Map<String, Int> = emptyMap(),
    val note: String = "",
    /** Takes back that it was done. Null if it was not yet. */
    val onUndo: (() -> Unit)? = null,
    val onSave: (Map<String, Int>, String) -> Unit,
)

/** The values that were noted, in one line, or null if there are none. */
internal fun notedValues(action: Action, measures: Map<String, Int>): String? =
    action.measures.entries.sortedWith(compareBy({ it.value.order }, { it.key })).mapNotNull { (key, m) -> measures[key]?.let { "${m.title} $it" } }
        .joinToString(" · ").ifEmpty { null }

/** All that was noted, or null if it was nothing. */
internal fun noted(action: Action, measures: Map<String, Int>, note: String): String? =
    listOfNotNull(notedValues(action, measures), note.ifBlank { null }).joinToString(" · ").ifEmpty { null }

/** With more values than this they are written instead of touched. */
private const val MANY_VALUES = 11

private fun scaleOf(m: Measure) = nameOf(m.scale)
private fun nameOf(scale: IntRange) = t("de ${scale.first} a ${scale.last}", "from ${scale.first} to ${scale.last}")

/** Every value has to be filled in: what is not wanted should not be asked for. Only what was already noted without one can stay so. */
@Composable
internal fun NotingDialog(noting: Noting, onClose: () -> Unit) {
    val asked = remember(noting) { noting.action.measuresAsked }
    val texts = remember(noting) { mutableStateMapOf<String, String>().apply { noting.measures.forEach { (key, value) -> put(key, "$value") } } }
    var note by remember(noting) { mutableStateOf(noting.note) }
    val isValid = asked.all { (key, m) ->
        val value = texts[key].orEmpty().trim()
        // What was noted with another scale is still what it was.
        if (value.isEmpty()) noting.onUndo != null && key !in noting.measures
        else value.toIntOrNull().let { it in m.from..m.to || it != null && it == noting.measures[key] }
    }
    AlertDialog(
        onDismissRequest = onClose,
        // Five values with their meaning only fit side by side if it takes nearly the whole width.
        modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(noting.action.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (noting.action.note.isNotBlank()) {
                    var isExplained by remember(noting) { mutableStateOf(false) }
                    if (isExplained) Text(noting.action.note, style = MaterialTheme.typography.bodyMedium)
                    TextButton({ isExplained = !isExplained }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (isExplained) t("Ocultar la nota de la acción", "Hide the note of the action") else t("Ver la nota de la acción", "Show the note of the action"))
                    }
                }
                for ((key, m) in asked) {
                    val value = texts[key]?.trim()?.toIntOrNull()
                    if (m.to.toLong() - m.from < MANY_VALUES) {
                        Text(m.title, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                        ValueCells(m, value) { texts[key] = if (it == value) "" else "$it" }
                        // What fits in the value itself is not said twice.
                        MeaningOf(value, m.meanings.filterValues { it != shortMeaning(it) })
                    } else {
                        OutlinedTextField(
                            texts[key].orEmpty(), { texts[key] = it }, Modifier.fillMaxWidth().padding(top = 8.dp),
                            label = { Text("${m.title}, ${scaleOf(m)}") },
                            supportingText = if (m.meanings.isEmpty()) null else { { MeaningOf(value, m.meanings) } },
                            singleLine = true, shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
                OutlinedTextField(
                    note, { note = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text(t("Nota", "Note")) }, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                // It keeps its room when it is no longer needed, so that nothing moves.
                if (asked.isNotEmpty() && noting.onUndo == null) Text(
                    t("Hacen falta todos los valores. La nota es opcional.", "Every value is needed. The note is optional."),
                    Modifier.padding(top = 8.dp).then(if (isValid) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                noting.onUndo?.let { undo ->
                    TextButton({
                        onClose()
                        undo()
                    }) { Text(t("Quitar de hechas", "It is not done")) }
                }
            }
        },
        confirmButton = {
            TextButton({
                onClose()
                val values = texts.mapNotNull { (key, text) -> text.trim().toIntOrNull()?.let { key to it } }.toMap()
                noting.onSave(values, note.trim())
            }, enabled = isValid) { Text(if (noting.onUndo == null) t("Hecho", "Done") else t("Guardar", "Save")) }
        },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

private val CELL_TEXTS = listOf(12.sp, 11.sp, 10.sp)

/** The values side by side, all of the same size, in as few lines as their meanings let. */
@Composable
private fun ValueCells(m: Measure, chosen: Int?, onTouch: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val values = (m.from..m.to).toList()
    val labels = values.associateWith { m.meanings[it]?.let(::shortMeaning).orEmpty() }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    val (columns, size) = remember(m, maxWidth, density) {
        val words = labels.values.flatMap { it.split(' ') }.distinct()
        fun fits(columns: Int, size: TextUnit): Boolean {
            val room = with(density) { ((maxWidth - CELL_GAP * (columns - 1)) / columns - CELL_PADDING * 2).roundToPx() }
            return words.all { measurer.measure(it, style.copy(fontSize = size), density = density).size.width <= room }
        }
        val most = if (values.size <= 6) values.size else (values.size + 1) / 2
        // One left alone in the last line looks like a mistake.
        (most downTo 1).filter { it == 1 || values.size % it != 1 }.firstNotNullOfOrNull { columns -> CELL_TEXTS.firstOrNull { fits(columns, it) }?.let { columns to it } } ?: (1 to CELL_TEXTS.first())
    }
    Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        for (line in values.chunked(columns)) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
            for (value in line) {
                val isChosen = value == chosen
                val colors = MaterialTheme.colorScheme
                Surface(
                    selected = isChosen, onClick = { onTouch(value) },
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                        .semantics { contentDescription = listOfNotNull("${m.title}: $value", m.meanings[value]).joinToString(". ") },
                    shape = MaterialTheme.shapes.small,
                    color = if (isChosen) colors.secondaryContainer else Color.Transparent,
                    contentColor = if (isChosen) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    border = BorderStroke(1.dp, if (isChosen) colors.onSecondaryContainer else colors.outlineVariant),
                ) {
                    Column(Modifier.padding(horizontal = CELL_PADDING, vertical = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                        Text("$value", style = MaterialTheme.typography.titleMedium)
                        labels.getValue(value).ifEmpty { null }?.let { Text(it, fontSize = size, style = style, textAlign = TextAlign.Center) }
                    }
                }
            }
            repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private val CELL_GAP = 4.dp
private val CELL_PADDING = 3.dp

/** It always takes the room of the longest one, so that nothing below moves when choosing. */
@Composable
private fun MeaningOf(value: Int?, meanings: Map<Int, String>) = Box {
    for ((of, meaning) in meanings) {
        Text(
            meaning, if (of == value) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What an action asks for each time it is done, to add, change and remove. */
@Composable
internal fun Measures(store: AppStore, action: Action, change: (Action.() -> Action) -> Unit) {
    val asked = action.measuresAsked
    var changing by remember { mutableStateOf<String?>(null) }
    GroupHeader(t("Qué anotar al hacerla", "What to note when doing it"), null)
    for ((key, m) in asked) ValueRow(m.title, scaleOf(m)) { changing = key }
    if (asked.isEmpty()) {
        Hint(t("Por ejemplo, energía de 1 a 5. Al marcarla podrás tocar el valor y añadir una nota.", "For example, energy from 1 to 5. When you mark it you can touch the value and add a note."))
        // The same keys, so that what is noted in one can be compared with the other.
        store.data.actions.values.filter { it.id != action.id && it.measuresAsked.isNotEmpty() }
            .distinctBy { other -> other.measuresAsked.map { it.first } }.take(3)
            .forEach { other ->
                QuietButton(t("Lo mismo que «${other.name}»", "The same as “${other.name}”")) { change { other.measuresAsked.fold(this) { all, (key, m) -> all.withMeasure(key, m) } } }
            }
    }
    AddField(t("Añadir algo que anotar", "Add something to note")) { name ->
        val key = Database.newId()
        change { withMeasure(key, measureOf(name, measures.values.orderAfter { it.order })) }
        // So that what was made of a long text is seen, and can be changed.
        if (shortName(name) != name) changing = key
    }
    changing?.let { key ->
        // Another phone may have removed it.
        val measure = action.measures[key] ?: return@let
        MeasureDialog(
            measure, onClose = { changing = null },
            onRemove = {
                val isUsed = store.data.records.of(action.id).any { key in it.measures }
                change { copy(measures = if (isUsed) measures + (key to measure.copy(retired = true)) else measures - key) }
            },
        ) { new -> change { withMeasure(key, new) } }
    }
}

@Composable
private fun MeasureDialog(measure: Measure, onClose: () -> Unit, onRemove: () -> Unit, onSave: (Measure) -> Unit) {
    var name by remember { mutableStateOf(measure.title) }
    var from by remember { mutableStateOf("${measure.from}") }
    var to by remember { mutableStateOf("${measure.to}") }
    // What was written here. The rest comes from the text of the name, if it is about this scale.
    val written = remember { mutableStateMapOf<Int, String>().apply { putAll(measure.meanings) } }
    val short = shortName(name)
    val help = when {
        short != name.trim() -> t("Se llamará «$short». Lo que no sea explicar un valor irá a la nota de la acción.", "It will be called “$short”. What does not explain a value will go to the note of the action.")
        else -> t("Una o dos palabras. También puedes pegar un texto con líneas como «1 = Agotado».", "One or two words. You can also paste a text with lines such as “1 = Worn out”.")
    }
    val first = from.trim().toIntOrNull()
    val last = to.trim().toIntOrNull()
    val isValid = short.isNotBlank() && first != null && last != null && first < last
    val scale = if (first != null && last != null && first < last) first..last else null
    val explained = remember(name) { Explained(name) }
    val fits = scale != null && explained.fits(scale)
    fun meaning(value: Int) = written[value] ?: explained.meanings[value].takeIf { fits }.orEmpty()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Qué anotar", "What to note")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), label = { Text(t("Nombre", "Name")) },
                    supportingText = { Text(help) },
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((label, text, write) in listOf(
                        Triple(t("Desde", "From"), from) { it: String -> from = it }, Triple(t("Hasta", "To"), to) { it: String -> to = it },
                    )) OutlinedTextField(
                        text, write, Modifier.weight(1f), label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                if (scale != null && scale.last.toLong() - scale.first < MANY_VALUES) {
                    Text(t("Qué significa cada valor, si quieres verlo al marcar", "What each value means, if you want to see it when marking"), style = MaterialTheme.typography.titleSmall)
                    val other = explained.scale
                    if (other != null && !fits && written.isEmpty()) {
                        Text(
                            t("El texto explica valores ${nameOf(other)}, y esta medida va ${nameOf(scale)}. No se ha repartido para no equivocar ninguno.", "The text explains values ${nameOf(other)}, and this measure goes ${nameOf(scale)}. It was not shared out, so as not to get any wrong."),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val inOrder = explained.meanings.entries.sortedBy { it.key }
                        if (inOrder.size == scale.count()) TextButton({ scale.zip(inOrder).forEach { (value, m) -> written[value] = m.value } }) {
                            Text(t("Repartirlo en orden: ${inOrder.first().key} pasa a ser ${scale.first}", "Share it out in order: ${inOrder.first().key} becomes ${scale.first}"))
                        }
                    }
                    for (value in scale) OutlinedTextField(
                        meaning(value), { written[value] = it }, Modifier.fillMaxWidth(), label = { Text("$value") }, maxLines = 3, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }
                TextButton({
                    onClose()
                    onRemove()
                }) { Text(t("Dejar de anotarlo", "Stop noting it")) }
            }
        },
        confirmButton = {
            TextButton({
                onClose()
                // Of a scale with many values, only those that already had one keep it.
                val meanings = (scale!!.takeIf { it.last.toLong() - it.first < MANY_VALUES } ?: written.keys.sorted()).associateWith { meaning(it).trim() }.filterValues { it.isNotEmpty() }
                onSave(measure.copy(name = name.trim(), from = scale.first, to = scale.last, meanings = meanings))
            }, enabled = isValid) { Text(t("Guardar", "Save")) }
        },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}
