// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Capture
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Prize
import gtd.core.Project
import gtd.core.Tag
import gtd.core.orderAfter
import gtd.data.Database

private fun nameOf(entity: Entity): String? = when (entity) {
    is Action -> entity.name
    is Project -> entity.name
    is Area -> entity.name
    is Capture -> entity.text
    is Tag -> entity.name
    is Goal -> entity.name
    is Attribute -> entity.name
    is Prize -> entity.name
    else -> null
}

private fun kindOf(entity: Entity): String = when (entity) {
    is Action -> if (entity.isRoutine) t("Rutina", "Routine") else t("Acción", "Action")
    is Project -> t("Proyecto", "Project")
    is Area -> t("Área", "Area")
    is Capture -> t("Bandeja", "Inbox")
    is Tag -> t("Etiqueta", "Tag")
    is Goal -> t("Objetivo", "Goal")
    is Attribute -> t("Atributo", "Attribute")
    is Prize -> t("Recompensa", "Reward")
    else -> ""
}

/** Letters without accents or capitals, to find «música» by writing «musica». */
internal fun plain(text: String) = text.lowercase().map { c ->
    when (c) {
        'á', 'à', 'ä', 'â' -> 'a'
        'é', 'è', 'ë', 'ê' -> 'e'
        'í', 'ì', 'ï', 'î' -> 'i'
        'ó', 'ò', 'ö', 'ô' -> 'o'
        'ú', 'ù', 'ü', 'û' -> 'u'
        else -> c
    }
}.joinToString("")

@Composable
fun SearchScreen(ui: Ui) {
    var text by rememberSaveable { mutableStateOf("") }
    val data = ui.store.data
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val found = remember(text, data) {
        val words = plain(text).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return@remember emptyList()
        val everything = data.areas.values + data.goals.values + data.projects.values + data.actions.values + data.captures.values
        everything.mapNotNull { entity ->
            val name = plain(nameOf(entity).orEmpty())
            val rest = plain((entity as? Action)?.note ?: (entity as? Project)?.note.orEmpty())
            if (words.all { it in name || it in rest }) entity to words.count { it in name } else null
        }.sortedByDescending { it.second }.take(100).map { it.first }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(ui, t("Buscar", "Search"))
        OutlinedTextField(
            text, { text = it },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).focusRequester(focus),
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (found.isEmpty() && text.isNotBlank()) item { Empty(t("No hay nada con ese texto", "There is nothing with that text")) }
            items(found, key = { it.id }) { entity ->
                OptionRow(nameOf(entity).orEmpty(), kindOf(entity)) {
                    ui.nav.open(
                        when (entity) {
                            is Action -> Route.EditAction(entity.id)
                            is Capture -> Route.Inbox
                            is Goal -> Route.ShowGoal(entity.id)
                            else -> Route.ShowPlace(entity.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun TagsScreen(ui: Ui) {
    val store = ui.store
    var renaming by remember { mutableStateOf<Tag?>(null) }
    Page(ui, t("Etiquetas", "Tags")) {
        Hint(t("Toca una para cambiarle el nombre. Mantén pulsado para borrarla.", "Touch one to rename it. Hold it to delete it."))
        NewBlock()
        for (tag in store.data.tags.values.sortedBy { it.name.lowercase() }) {
            HoldRow(tag.name, t("Borrar", "Delete"), { renaming = tag }) {
                ui.offerUndo(t("${tag.name}, borrada", "${tag.name}, deleted"), store.delete(tag))
            }
        }
        AddField(t("Nueva etiqueta", "New tag")) { store.tag(it) }
    }
    renaming?.let { tag ->
        AskDialog(t("Nombre", "Name"), tag.name, onClose = { renaming = null }) { store.save(tag.copy(name = it)) }
    }
}

@Composable
fun TrashScreen(ui: Ui) {
    val store = ui.store
    val deleted = remember(store.data) { store.recentlyDeleted().filter { nameOf(it) != null } }
    Page(ui, t("Papelera", "Trash")) {
        Hint(t("Lo borrado en los últimos 30 días. Toca algo para recuperarlo.", "What was deleted in the last 30 days. Touch something to bring it back."))
        if (deleted.isEmpty()) Empty(t("No hay nada borrado", "Nothing was deleted"))
        NewBlock()
        for (entity in deleted) {
            OptionRow(nameOf(entity).orEmpty(), kindOf(entity)) {
                ui.offerUndo(t("Recuperado", "Brought back"), store.save(entity))
            }
        }
    }
}

internal val LICENSES = mapOf("gpl-3.0" to "GPL 3.0", "apache-2.0" to "Apache 2.0", "others" to null)

internal fun nameOfLicense(file: String) = LICENSES[file]?.let { t("Licencia ", "Licence ") + it } ?: t("Otras licencias", "Other licences")

/** By paragraphs, so that a long one does not have to be laid out whole. They are in English, as they were written. */
@Composable
fun LicenseScreen(ui: Ui, file: String) {
    val paragraphs = remember(file) { ui.platform.license(file).trim('\n').split(Regex("\n\\s*\n")) }
    Column(Modifier.fillMaxSize()) {
        TopBar(ui, nameOfLicense(file))
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(paragraphs) { p -> Text(p.lines().joinToString(" ") { it.trim() }.trim(), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun exampleAreas() = listOf(
    t("Salud", "Health"), t("Hogar", "Home"), t("Trabajo", "Work"), t("Familia y amigos", "Family and friends"),
    t("Aprender", "Learning"), t("Dinero", "Money"), t("Ocio", "Leisure"),
)

/** The examples whose name no area has yet. */
internal fun AppStore.missingAreas(): List<String> {
    val names = data.areas.values.mapTo(HashSet()) { it.name.trim().lowercase() }
    return exampleAreas().filter { it.lowercase() !in names }
}

/** For whoever did not start with them, such as after importing. */
@Composable
fun ExampleAreasScreen(ui: Ui) = Page(ui, t("Áreas de ejemplo", "Example areas")) {
    val store = ui.store
    val missing = store.missingAreas()
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val own = store.openAreas.sortedBy { it.order }.map { it.name }
    if (own.isNotEmpty()) Hint(t("Ya tienes: ", "You already have: ") + own.joinToString(", ") + ".")
    if (missing.isEmpty()) return@Page Hint(t("Ya tienes todas las de ejemplo.", "You already have all the examples."))
    Hint(t("Un área es una parte de tu vida que no se termina. Elige las que quieras añadir.", "An area is a part of your life that never finishes. Choose those you want to add."))
    Choices(missing.map { it to it }, { it in chosen }) { chosen = if (it in chosen) chosen - it else chosen + it }
    MainButton(t("Añadir", "Add"), chosen.any { it in missing }) {
        val first = store.data.areas.values.orderAfter { it.order }
        val areas = missing.filter { it in chosen }.mapIndexed { i, name -> Area(Database.newId(), name, order = first + i) }
        val undo = store.save(*areas.toTypedArray())
        ui.nav.open(Tab.AREAS)
        ui.offerUndo(t("Áreas añadidas", "Areas added"), undo)
    }
    QuietButton(t("Ahora no", "Not now")) { ui.nav.back() }
}

/** The first thing one sees. One screen, and everything in it can be changed later. */
@Composable
fun StartScreen(ui: Ui) {
    val suggested = exampleAreas()
    var chosen by rememberSaveable { mutableStateOf(suggested.take(4)) }
    var own by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 24.dp)) {
        ScreenTitle(t("¿Qué partes de tu vida quieres cuidar?", "Which parts of your life do you want to look after?"))
        Hint(t("Son un punto de partida. Podrás cambiarlas, borrarlas o añadir otras.", "They are a starting point. You can change them, delete them or add others."))
        Choices((suggested + own).map { it to it }, { it in chosen }) { chosen = if (it in chosen) chosen - it else chosen + it }
        AddField(t("Otra", "Another one"), Modifier.padding(bottom = 16.dp)) {
            if (it !in suggested + own) own = own + it
            if (it !in chosen) chosen = chosen + it
        }
        MainButton(t("Empezar", "Start")) {
            val areas = (suggested + own).filter { it in chosen }.mapIndexed { i, name -> Area(Database.newId(), name, order = i + 1.0) }
            if (areas.isNotEmpty()) ui.store.save(*areas.toTypedArray())
            ui.store.finishStart()
        }
        if (ui.platform.sync != null) {
            QuietButton(t("Ya uso la app en otro teléfono", "I already use the app on another phone")) {
                ui.store.finishStart()
                ui.nav.open(Route.Sync)
            }
        }
        QuietButton(t("Vengo de Todoist", "I come from Todoist")) {
            ui.store.finishStart()
            ui.nav.open(Route.Import)
        }
    }
}
