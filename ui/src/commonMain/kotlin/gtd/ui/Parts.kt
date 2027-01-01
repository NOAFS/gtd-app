// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** The bar of a screen one can go back from. */
@Composable
fun TopBar(ui: Ui, title: String, over: String? = null, actions: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    // At the right of a list one does not go back, because one has not left it.
    if (LocalLayout.current == Layout.TWO && ui.nav.detail != null && ui.nav.isDetailFirst && ui.nav.route == ui.nav.detail)
        IconButton(ui.nav::back, Modifier.semantics { contentDescription = t("Cerrar", "Close") }) { CloseIcon() }
    else IconButton(ui.nav::back, Modifier.semantics { contentDescription = t("Volver", "Back") }) { BackIcon() }
    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
        if (over != null) Text(over, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    actions()
}

/**
 * A screen with a bar and content that scrolls and leaves room for the keyboard. If it changes one
 * thing, [title] is its name, and what is changed goes [over] it.
 */
@Composable
fun Page(ui: Ui, title: String, over: String? = null, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(ui, title, over, actions)
        val state = rememberScrollState()
        val scroll = remember(state) { PageScroll(state) }
        CompositionLocalProvider(LocalPageScroll provides scroll) {
            Blocks(Modifier.fillMaxSize().onGloballyPositioned { scroll.view = it }.verticalScroll(state).padding(bottom = 32.dp), content)
        }
    }

/** A screen that asks [question], the one [at] of [count], with the [buttons] to go on always in sight. */
@Composable
internal fun QuestionPage(
    ui: Ui,
    title: String,
    question: String,
    at: Int,
    count: Int,
    buttons: @Composable () -> Unit,
    content: @Composable () -> Unit,
) = Column(Modifier.fillMaxSize().imePadding()) {
    TopBar(ui, title)
    LinearProgressIndicator({ (at + 1f) / count }, Modifier.fillMaxWidth().padding(horizontal = 20.dp))
    Blocks(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(
            question,
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        content()
    }
    buttons()
}

class MenuScope(private val close: () -> Unit) {
    @Composable
    fun Item(text: String, onClick: () -> Unit) = DropdownMenuItem({ Text(text) }, {
        close()
        onClick()
    })
}

@Composable
fun SearchButton(ui: Ui) =
    IconButton({ ui.nav.open(Route.Search) }, Modifier.semantics { contentDescription = t("Buscar", "Search") }) { SearchIcon() }

@Composable
fun MoreMenu(content: @Composable MenuScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            { open = true },
            Modifier.semantics { contentDescription = t("Más opciones", "More options") },
        ) { MoreIcon() }
        DropdownMenu(open, { open = false }) { MenuScope { open = false }.content() }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * The name of a value on the left and the value on the right, or below if they do not fit with
 * large text. Touching it changes it.
 */
@Composable
fun ValueRow(name: String, value: String, onClick: () -> Unit) = ValueRow(name, value, null, onClick)

/** The same with a [detail] about it below. */
@Composable
fun ValueRow(name: String, value: String, detail: String?, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().underlined().clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = if (isWide) 44.dp else 52.dp).padding(horizontal = 20.dp, vertical = if (detail == null) 8.dp else 12.dp),
    verticalArrangement = Arrangement.Center,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, Modifier.padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
    if (detail != null) Detail(detail)
}

/** How far to the right goes what belongs to the thing above it. */
internal val DETAIL_INDENT = 16.dp

/** Something more about the thing above it, close to it and further to the right. */
@Composable
internal fun Detail(text: String) = Text(
    text,
    Modifier.padding(start = DETAIL_INDENT, top = 2.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun SwitchRow(name: String, help: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().underlined().toggleable(on, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        if (help != null) {
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Switch(on, null)
}

/** A few options of which one is chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<Pair<T, String>>, chosen: (T) -> Boolean, onChoose: (T) -> Unit) = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    for ((value, text) in options) FilterChip(chosen(value), { onChoose(value) }, { Text(text) })
}

/**
 * A text that saves itself shortly after one stops writing, and on leaving. While one is writing,
 * changes from another phone do not move the text.
 */
@Composable
fun SavedText(
    saved: String,
    label: String?,
    onSave: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    required: Boolean = false,
    start: Dp = 20.dp,
) {
    var text by remember { mutableStateOf(saved) }
    var lastSaved by remember { mutableStateOf(saved) }
    val save by rememberUpdatedState(onSave)
    fun saveNow() {
        if (text != lastSaved && !(required && text.isBlank())) {
            lastSaved = text
            save(text)
        }
    }
    LaunchedEffect(saved) {
        if (text == lastSaved) text = saved
        lastSaved = saved
    }
    LaunchedEffect(text) {
        delay(700)
        saveNow()
    }
    DisposableEffect(Unit) { onDispose { saveNow() } }
    OutlinedTextField(
        text, { text = it },
        modifier.fillMaxWidth().padding(start = start, end = 20.dp, top = 4.dp, bottom = 4.dp),
        label = label?.let { { Text(it) } },
        singleLine = singleLine,
        isError = required && text.isBlank(),
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** Adds something with a line of text. Stays ready to add another. */
@Composable
fun AddField(hint: String, modifier: Modifier = Modifier, isNumber: Boolean = false, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun add() {
        if (text.isNotBlank()) onAdd(text.trim())
        text = ""
    }
    OutlinedTextField(
        text, { text = it },
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        placeholder = { Text(hint) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            keyboardType = if (isNumber) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { add() }),
        trailingIcon = {
            if (text.isNotBlank()) {
                IconButton(::add, Modifier.semantics { contentDescription = t("Añadir", "Add") }) { PlusIcon() }
            }
        },
    )
}

/** Asks for one text or number. */
@Composable
fun AskDialog(
    title: String,
    initial: String = "",
    isNumber: Boolean = false,
    canBeEmpty: Boolean = false,
    unit: String = "",
    help: String? = null,
    isPassword: Boolean = false,
    /** Whoever is choosing a password has to see it: a slip could never be put right. */
    startsHidden: Boolean = isPassword,
    accept: (String) -> Boolean = { true },
    onClose: () -> Unit,
    onAnswer: (String) -> Unit,
) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    var isHidden by remember { mutableStateOf(startsHidden) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val isValid = when {
        text.text.isBlank() -> canBeEmpty
        isNumber -> readNumber(text.text) != null && accept(text.text.trim())
        else -> accept(text.text.trim())
    }
    fun answer() {
        if (!isValid) return
        onClose()
        onAnswer(text.text.trim())
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus),
                singleLine = true,
                // At the end of the line it would not be seen until something is written.
                label = unit.ifBlank { null }?.let { { Text(it) } },
                supportingText = help?.let { { Text(it) } },
                shape = MaterialTheme.shapes.medium,
                visualTransformation = if (isHidden) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = if (!isPassword) null else ({
                    TextButton({ isHidden = !isHidden }) { Text(if (isHidden) t("Ver", "Show") else t("Ocultar", "Hide")) }
                }),
                // The keyboard must neither learn a password nor give it a capital.
                keyboardOptions = KeyboardOptions(
                    capitalization = if (isPassword) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                    autoCorrectEnabled = !isPassword,
                    keyboardType = if (isPassword) KeyboardType.Password else if (isNumber) KeyboardType.Decimal else KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { answer() }),
            )
        },
        confirmButton = { TextButton(::answer, enabled = isValid) { Text(t("Aceptar", "OK")) } },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

/** Hours and minutes in two fields that say which is which. [onChange] gets the minutes of both, or null if there are none. */
@Composable
fun TimeFields(minutes: Int?, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (Int?) -> Unit) {
    var hour by remember { mutableStateOf(minutes?.div(60)?.takeIf { it > 0 }?.toString().orEmpty()) }
    var minute by remember { mutableStateOf(minutes?.rem(60)?.takeIf { it > 0 }?.toString().orEmpty()) }
    fun total() = ((readNumber(hour) ?: 0.0) * 60 + (readNumber(minute) ?: 0.0)).roundToInt().takeIf { it > 0 }

    @Composable
    fun RowScope.Field(name: String, text: String, action: ImeAction, write: (String) -> Unit) = OutlinedTextField(
        text,
        {
            if (it.isBlank() || it.length <= 5 && readNumber(it) != null) {
                write(it.trim())
                onChange(total())
            }
        },
        Modifier.weight(1f),
        label = { Text(name) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = action),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(t("Horas", "Hours"), hour, ImeAction.Next) { hour = it }
        Field(t("Minutos", "Minutes"), minute, ImeAction.Done) { minute = it }
    }
}

/** Asks for a time within a day, or none. */
@Composable
fun TimeDialog(title: String, initial: Int?, onClose: () -> Unit, onAnswer: (Int?) -> Unit) {
    var minutes by rememberSaveable { mutableStateOf(initial) }
    val isValid = (minutes ?: 0) <= 24 * 60
    fun answer() {
        if (!isValid) return
        onClose()
        onAnswer(minutes)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { TimeFields(minutes, onDone = ::answer) { minutes = it } },
        confirmButton = { TextButton(::answer, enabled = isValid) { Text(t("Aceptar", "OK")) } },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

/** A number of zero or more, written with a comma or a point. */
fun readNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it < 1e9 }

@Composable
fun ListDialog(
    title: String,
    onClose: () -> Unit,
    closeText: String = t("Cancelar", "Cancel"),
    confirmButton: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
    confirmButton = confirmButton,
    dismissButton = { TextButton(onClose) { Text(closeText) } },
)

/** Something that has to be read once. */
@Composable
fun Notice(title: String, text: String, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = {},
    title = { Text(title) },
    text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = { TextButton(onClose) { Text(t("Entendido", "Got it")) } },
)

/** Asks before doing something. The button that does it says what it is: [action]. */
@Composable
fun ConfirmDialog(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton({
            onClose()
            onConfirm()
        }) { Text(action) }
    },
    dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
)

/** In a screen that keeps nothing until its button [save] is touched, asks whoever goes back with something changed. */
@Composable
internal fun AskBeforeLosing(ui: Ui, isChanged: Boolean, save: String, onLeave: () -> Unit = {}) = AskBeforeLosing(
    ui, isChanged, t("Los cambios no se han guardado", "The changes have not been saved"),
    t("Se guardan con el botón «$save», al final de la pantalla.", "They are saved with the button “$save”, at the end of the screen."), onLeave,
)

/** [onLeave] is for whoever keeps what is not saved, to forget it. */
@Composable
internal fun AskBeforeLosing(ui: Ui, isChanged: Boolean, title: String, text: String, onLeave: () -> Unit = {}) {
    var isAsking by remember { mutableStateOf(false) }
    DisposableEffect(isChanged) {
        val ask = { isAsking = true }
        if (isChanged) ui.nav.askBeforeLeaving = ask
        onDispose { if (ui.nav.askBeforeLeaving === ask) ui.nav.askBeforeLeaving = null }
    }
    fun stay() {
        isAsking = false
        ui.nav.stay()
    }
    if (isAsking) AlertDialog(
        onDismissRequest = ::stay,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(::stay) { Text(t("Seguir aquí", "Stay here")) } },
        dismissButton = {
            TextButton({
                isAsking = false
                onLeave()
                ui.nav.leave()
            }) { Text(t("Salir sin guardar", "Leave without saving")) }
        },
    )
}

/** Something is being done, and nobody knows how long it will take. */
@Composable
fun WorkingBar() = LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))

@Composable
fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick,
    Modifier.afterBlock.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).heightIn(min = 52.dp),
    enabled = enabled,
    shape = MaterialTheme.shapes.medium,
) { Text(text) }

@Composable
fun QuietButton(text: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text(text) }

/** Runs [work] while the person can see the app, and starts it again on coming back. */
@Composable
internal fun WhileVisible(key: Any?, work: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lifecycle) {
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged()
            .collectLatest { isVisible -> if (isVisible) work() }
    }
}
