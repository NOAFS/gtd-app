// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Capture
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Prize
import gtd.core.Project
import gtd.core.RecordType
import gtd.core.Status
import gtd.core.Tag
import gtd.core.isOver
import gtd.core.orderAfter
import gtd.core.search
import gtd.core.statusOf
import gtd.core.title
import gtd.data.Database

internal fun kindOf(entity: Entity): String = when (entity) {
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

/** What [entity] is and how it is, to tell what is done or paused from what is still to do. */
private fun kindAndStatus(store: AppStore, entity: Entity): String {
    val status = store.data.statusOf(entity, store.today)
    val how = when {
        store.data.isOver(entity) -> {
            val day = store.data.records.of(entity.id).lastOrNull { it.type == RecordType.DONE }?.day
            if (day == null) t("Cerrada", "Closed") else t("Hecha · ", "Done · ") + relativeDate(day, store.today)
        }
        entity is Action && status == Status.CLOSED -> t("Cerrada", "Closed")
        entity is Action && !entity.isRoutine && status == Status.ACTIVE -> t("Pendiente", "To do")
        else -> status?.takeIf { it != Status.ACTIVE }?.let(::nameOf)
    }
    return listOfNotNull(kindOf(entity), how).joinToString(" · ")
}

/** Something that was found, which opens when it is touched. */
@Composable
internal fun FoundRow(ui: Ui, entity: Entity, beforeOpening: () -> Unit = {}) =
    OptionRow(entity.title.orEmpty(), kindAndStatus(ui.store, entity), lines = 3) {
        beforeOpening()
        ui.nav.open(
            when (entity) {
                is Action -> Route.EditAction(entity.id)
                is Capture -> Route.Clarify(entity.id)
                is Goal -> Route.ShowGoal(entity.id)
                else -> Route.ShowPlace(entity.id)
            },
        )
    }

@Composable
fun SearchScreen(ui: Ui) {
    var text by rememberSaveable { mutableStateOf("") }
    val data = ui.store.data
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val found = remember(text, data) { data.search(text) }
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
                FoundRow(ui, entity)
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
    val deleted = remember(store.data) { store.recentlyDeleted().filter { it.title != null } }
    var chosen by remember { mutableStateOf<Entity?>(null) }
    var erasing by remember { mutableStateOf<List<Entity>>(emptyList()) }
    Page(ui, t("Papelera", "Trash")) {
        Hint(
            t(
                "Lo borrado en los últimos 30 días. Toca algo para recuperarlo o eliminarlo. Pasado ese tiempo se elimina solo.",
                "What was deleted in the last 30 days. Touch something to bring it back or to erase it. After that time it is erased by itself.",
            ),
        )
        if (deleted.isEmpty()) Empty(t("No hay nada borrado", "Nothing was deleted"))
        NewBlock()
        for (entity in deleted) {
            OptionRow(entity.title.orEmpty(), kindOf(entity)) { chosen = entity }
        }
        if (deleted.isNotEmpty()) {
            NewBlock()
            QuietButton(t("Vaciar la papelera", "Empty the trash")) { erasing = deleted }
        }
    }
    chosen?.let { entity ->
        ListDialog(entity.title.orEmpty(), { chosen = null }) {
            fun bringBack(vararg entities: Entity) {
                chosen = null
                ui.offerUndo(t("Recuperado", "Brought back"), store.save(*entities))
            }
            val inside = store.deletedInside(entity, deleted)
            if (inside.isNotEmpty()) {
                OptionRow(
                    t("Recuperar con lo que tenía dentro", "Bring back with what was inside"),
                    if (inside.size == 1) t("1 cosa más de la papelera", "1 more thing from the trash") else t("${inside.size} cosas más de la papelera", "${inside.size} more things from the trash"),
                ) { bringBack(entity, *inside.toTypedArray()) }
            }
            OptionRow(if (inside.isEmpty()) t("Recuperar", "Bring back") else t("Recuperar solo esto", "Bring back only this")) { bringBack(entity) }
            OptionRow(t("Eliminar para siempre", "Erase for good")) {
                chosen = null
                erasing = listOf(entity)
            }
        }
    }
    if (erasing.isNotEmpty()) {
        val entities = erasing
        EraseDialog(ui, entities) { erasing = emptyList() }
    }
}

private fun nameOf(trace: Trace) = when (trace) {
    Trace.NOTHING -> t("No dejar nada", "Leave nothing")
    Trace.NO_NAME -> t("Dejar que algo se hizo", "Leave that something was done")
    Trace.NAME -> t("Conservar solo el nombre", "Keep only the name")
}

private fun help(trace: Trace) = when (trace) {
    Trace.NOTHING -> t("Desaparece también de las estadísticas, con lo que sumó.", "It goes from the statistics too, with what it added.")
    Trace.NO_NAME -> t("Las estadísticas lo cuentan, sin nombre ni notas.", "Statistics count it, without its name or its notes.")
    Trace.NAME -> t("Sigue en las estadísticas con su nombre, sin notas, y no se te vuelve a pedir.", "It stays in the statistics with its name, without notes, and is not asked for again.")
}

@Composable
private fun EraseDialog(ui: Ui, entities: List<Entity>, onClose: () -> Unit) {
    var trace by remember { mutableStateOf(Trace.NO_NAME) }
    val hasTrace = remember { entities.any(ui.store::hasTrace) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(entities.singleOrNull()?.title ?: t("Vaciar la papelera", "Empty the trash")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    t(
                        "No se podrá recuperar. Se elimina de este aparato y de tu servidor, y de los demás aparatos cuando se sincronicen. " +
                            "En las copias semanal y mensual de cada aparato queda hasta que se renueven, y solo se renuevan si sigues usando la app.",
                        "It cannot be brought back. It is erased from this device and from your server, and from the others when they synchronise. " +
                            "In the weekly and monthly copies of each device it stays until they are renewed, and that only happens if you go on using the app.",
                    ),
                )
                if (hasTrace) {
                    Text(t("¿Qué dejar de lo que ya hiciste?", "What to leave of what you did?"), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                    for (one in Trace.entries) Row(
                        Modifier.fillMaxWidth().selectable(one == trace, role = Role.RadioButton) { trace = one }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(one == trace, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(nameOf(one), style = MaterialTheme.typography.bodyLarge)
                            Text(help(one), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                onClose()
                if (ui.store.erase(entities, trace)) {
                    ui.withdrawUndo()
                    ui.say(t("Eliminado", "Erased"))
                }
            }) { Text(t("Eliminar", "Erase")) }
        },
        dismissButton = { TextButton(onClose) { Text(t("Cancelar", "Cancel")) } },
    )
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
        ui.nav.openOverToday(Route.Areas)
        ui.offerUndo(t("Áreas añadidas", "Areas added"), undo)
    }
    QuietButton(t("Ahora no", "Not now")) { ui.nav.back() }
}

/** The first thing one sees. One screen, and everything in it can be changed later. */
@Composable
fun StartScreen(ui: Ui) {
    val suggested = exampleAreas()
    // By their place, because their names change with the language.
    var chosen by rememberSaveable { mutableStateOf(listOf(0, 1, 2, 3)) }
    var own by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val all = suggested + own
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 24.dp)) {
        ui.platform.language?.let { language ->
            // Each one in its own words, for who cannot read the rest.
            Choices(listOf(LanguageChoice.SPANISH, LanguageChoice.ENGLISH).map { it to nameOf(it) }, { (it == LanguageChoice.SPANISH) == Language.isSpanish }, language::choose)
        }
        ScreenTitle(t("¿Qué partes de tu vida quieres cuidar?", "Which parts of your life do you want to look after?"))
        Hint(t("Son un punto de partida. Podrás cambiarlas, borrarlas o añadir otras.", "They are a starting point. You can change them, delete them or add others."))
        Choices(all.mapIndexed { i, name -> i to name }, { it in chosen }) { chosen = if (it in chosen) chosen - it else chosen + it }
        AddField(t("Otra", "Another one"), Modifier.padding(bottom = 16.dp)) {
            val place = all.indexOf(it).takeIf { i -> i >= 0 } ?: all.size
            if (place == all.size) own = own + it
            if (place !in chosen) chosen = chosen + place
        }
        MainButton(t("Empezar", "Start")) {
            val areas = all.filterIndexed { i, _ -> i in chosen }.mapIndexed { i, name -> Area(Database.newId(), name, order = i + 1.0) }
            if (areas.isNotEmpty()) ui.store.save(*areas.toTypedArray())
            ui.store.finishStart()
        }
        if (ui.platform.sync != null) {
            QuietButton(t("Ya tengo datos de Urdimbre", "I already have Urdimbre data")) {
                ui.store.finishStart()
                ui.nav.open(Route.Sync)
            }
            Hint(
                here(
                    "Si usas la app en otro teléfono o la acabas de reinstalar: conecta tu servidor o abre una copia, y lo tendrás todo aquí.",
                    "If you use the app on another phone or have just installed it again: connect your server or open a copy, and you will have everything here.",
                ),
            )
        }
        QuietButton(t("Vengo de Todoist", "I come from Todoist")) {
            ui.store.finishStart()
            ui.nav.open(Route.Import)
        }
    }
}
