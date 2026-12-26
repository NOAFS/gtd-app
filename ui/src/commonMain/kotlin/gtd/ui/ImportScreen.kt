// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Area
import gtd.core.Capture
import gtd.core.Importance
import gtd.core.Project
import gtd.core.Tag
import gtd.core.todoist.ImportPlan
import gtd.core.todoist.LabelAs
import gtd.core.todoist.ProjectAs
import gtd.core.todoist.RoutineAs
import gtd.core.todoist.fetchLabels
import gtd.core.todoist.fetchTodoist
import gtd.sync.Problem
import gtd.sync.SyncException
import gtd.data.Database
import kotlinx.coroutines.CancellationException

@Composable
fun ImportScreen(ui: Ui) {
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var labels by remember { mutableStateOf<Map<String, Boolean>?>(null) }
    Page(ui, t("Importar de Todoist", "Import from Todoist")) {
        val now = plan
        val missing = labels
        when {
            now != null -> Preview(ui, now) { plan = it }
            missing != null -> MissingLabels(ui, missing) { labels = it }
            else -> ReadTodoist(ui, { plan = it }, { labels = it })
        }
    }
}

/** For whoever imported already: brings the labels that are not here, and nothing else. [labels] says which ones are chosen. */
@Composable
private fun MissingLabels(ui: Ui, labels: Map<String, Boolean>, onChange: (Map<String, Boolean>) -> Unit) {
    if (labels.isEmpty()) {
        Hint(t("Ya tienes todas tus etiquetas de Todoist.", "You already have all your labels of Todoist."))
        MainButton(t("Volver", "Back"), onClick = ui.nav::back)
        return
    }
    Hint(
        t(
            "Estas etiquetas de Todoist no están aquí. Elige cuáles quieres. Las que parecen una importancia, un tiempo o un área vienen sin marcar.",
            "These labels of Todoist are not here. Choose which ones you want. Those that look like an importance, a time or an area are not marked.",
        ),
    )
    for ((label, isChosen) in labels) SwitchRow(label, null, isChosen) { onChange(labels + (label to it)) }
    val chosen = labels.filterValues { it }.keys
    MainButton(if (chosen.isEmpty()) t("Elige cuáles añadir", "Choose which ones to add") else t("Añadir ${chosen.size}", "Add ${chosen.size}"), enabled = chosen.isNotEmpty()) {
        // Apart from the import, so that taking that back still finds all it brought.
        val undo = ui.store.save(*chosen.map { Tag(Database.newId(), it) }.toTypedArray())
        ui.nav.back()
        ui.offerUndo(if (chosen.size == 1) t("1 etiqueta añadida", "1 tag added") else t("${chosen.size} etiquetas añadidas", "${chosen.size} tags added"), undo)
    }
}

@Composable
private fun ReadTodoist(ui: Ui, onRead: (ImportPlan) -> Unit, onLabels: (Map<String, Boolean>) -> Unit) {
    var token by remember { mutableStateOf("") }
    val browser = LocalUriHandler.current
    var isReading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val imported = ui.store.imported

    fun read(work: suspend (get: suspend (String) -> String) -> Unit) {
        isReading = true
        problem = null
        ui.launch {
            try {
                work { ui.platform.fetch(it, token) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: FetchException) {
                problem = when (e.code) {
                    null -> if ((e.cause as? SyncException)?.problem == Problem.NotPostQuantum) explain(Problem.NotPostQuantum)
                    else t("No hay conexión con Todoist", "There is no connection with Todoist")
                    401, 403 -> t("Todoist no acepta este token", "Todoist does not accept this token")
                    else -> t("Todoist ha respondido con un error (${e.code})", "Todoist answered with an error (${e.code})")
                }
            } catch (_: IllegalArgumentException) {
                problem = t("No se entiende la respuesta de Todoist", "Todoist's answer cannot be understood")
            } finally {
                isReading = false
            }
        }
    }

    if (imported.isNotEmpty()) {
        Hint(t("Ya has importado. Si lo haces otra vez, todo estará repetido. Si solo te faltan etiquetas, usa «Traer solo etiquetas», más abajo.", "You have already imported. If you do it again, everything will be there twice. If you only miss labels, use “Bring only labels”, below."))
        QuietButton(t("Quitar lo que importé", "Remove what I imported")) {
            ui.store.undoImport()
            ui.say(t("Quitado. Sigue en la papelera 30 días.", "Removed. It stays in the trash for 30 days."))
        }
    }
    Hint(
        t(
            "En Todoist no cambia nada. Antes de guardar verás qué se va a crear.",
            "Nothing changes in Todoist. You will see what will be created before saving it.",
        ),
    )
    Hint(
        t(
            "Necesita tu clave de Todoist, que se llama «Token de la API». Está en Ajustes, Integraciones, Desarrollador.",
            "It needs your Todoist key, which is called “API token”. It is in Settings, Integrations, Developer.",
        ),
    )
    QuietButton(t("Abrir esa página de Todoist", "Open that page of Todoist")) { browser.openUri("https://todoist.com/prefs/integrations") }
    QuietButton(t("Ver la guía para encontrarla", "See the guide to find it")) {
        browser.openUri(t("https://www.todoist.com/es/help/todoist/integrations/find-your-api-token-Jpzx9IIlB", "https://www.todoist.com/help/todoist/integrations/find-your-api-token-Jpzx9IIlB"))
    }
    Hint(
        t(
            "Esa clave también permitiría cambiar cosas, porque Todoist no da otra. La app solo la usa para leer, una vez, y no la guarda.",
            "That key would also allow changing things, because Todoist gives no other. The app only uses it to read, once, and does not keep it.",
        ),
    )
    Hint(
        t(
            "No se traen las secciones, los recordatorios, los comentarios ni lo ya completado.",
            "Sections, reminders, comments and what is already completed are not brought.",
        ),
    )
    OutlinedTextField(
        token, { token = it.trim() },
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        label = { Text(t("Token de la API", "API token")) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        shape = MaterialTheme.shapes.medium,
    )
    val canRead = token.isNotEmpty() && !isReading
    MainButton(t("Leer mis tareas", "Read my tasks"), enabled = canRead) {
        read { get -> onRead(ImportPlan.guess(fetchTodoist(get), ui.store.openAreas)) }
    }
    if (canRead) {
        QuietButton(t("Traer solo etiquetas", "Bring only labels")) {
            read { get -> onLabels(ImportPlan.missing(fetchLabels(get), ui.store.data.tags.values, ui.store.openAreas)) }
        }
    }
    if (isReading) WorkingBar()
}

@Composable
private fun Preview(ui: Ui, plan: ImportPlan, onChange: (ImportPlan) -> Unit) {
    val store = ui.store
    val made = remember(plan) { plan.build(store.today, store.data.tags.values, store.openAreas, Database::newId) }
    val actions = made.filterIsInstance<Action>()

    GroupHeader(t("Se van a crear", "What will be created"), null)
    val lines = listOf(
        actions.count { !it.isRoutine } to t("Acciones", "Actions"),
        actions.count { it.isRoutine } to t("Rutinas y hábitos", "Routines and habits"),
        made.count { it is Project } to t("Proyectos", "Projects"),
        made.count { it is Area } to t("Áreas", "Areas"),
        made.count { it is Tag } to t("Etiquetas", "Tags"),
        made.count { it is Capture } to t("En la bandeja, porque su repetición no se entiende", "In the inbox, because their repetition cannot be understood"),
    )
    for ((count, what) in lines) if (count > 0) Hint("$what: $count")
    val reused = plan.data.projects.mapNotNull { plan.areaLike(it, store.openAreas)?.name }.distinct()
    if (reused.isNotEmpty()) Hint(t("Áreas que ya tienes y no se repiten: ", "Areas you already have, which are not repeated: ") + reused.joinToString(", "))
    Spacer(Modifier.height(8.dp))

    GroupHeader(t("Tus proyectos de Todoist", "Your Todoist projects"), null)
    Hint(
        t(
            "Son los que ves en el menú de Todoist, con cuántas tareas tiene cada uno. Toca uno para elegir en qué se convierte.",
            "They are the ones in the menu of Todoist, with how many tasks each has. Touch one to choose what it becomes.",
        ),
    )
    for (project in plan.data.projects.sortedBy { it.order }) {
        val count = plan.data.tasks.count { it.projectId == project.id }
        ChoiceRow("${project.name} ($count)", plan.projects.getValue(project.id), PROJECTS, ::nameOf, t("Tu proyecto «${project.name}» se convertirá en", "Your project “${project.name}” will become"), ::helpOf) {
            onChange(plan.copy(projects = plan.projects + (project.id to it)))
        }
    }

    if (plan.labels.isNotEmpty()) {
        GroupHeader(t("Qué significan tus etiquetas", "What your labels mean"), null)
        if (plan.labels.values.any { it == LabelAs.AnArea }) {
            Hint(
                t(
                    "Una etiqueta que es un área solo decide el sitio si el proyecto de la tarea no lo da. Si no, queda como etiqueta.",
                    "A label that is an area only decides the place if the project of the task does not give one. Otherwise it stays as a tag.",
                ),
            )
        }
        for ((label, meaning) in plan.labels) {
            val options = if (meaning is LabelAs.Minutes && meaning !in LABELS) LABELS + meaning else LABELS
            ChoiceRow(label, meaning, options, ::nameOf) { onChange(plan.copy(labels = plan.labels + (label to it))) }
        }
    }

    val routines = plan.data.tasks.filter { it.id in plan.routines && plan.projects[it.projectId] != ProjectAs.NOTHING }
    if (routines.isNotEmpty()) {
        GroupHeader(t("Lo que se repite", "What repeats"), null)
        Hint(
            t(
                "Un hábito caduca: si hoy no se hace, mañana empieza de cero. Una tarea que vuelve sigue pendiente hasta que la haces, y luego vuelve cuando le toque.",
                "A habit expires: if it is not done today, tomorrow starts afresh. A task that comes back stays pending until you do it, and then comes back when it is its turn.",
            ),
        )
        for (task in routines) {
            ChoiceRow(task.content, plan.routines.getValue(task.id), RoutineAs.entries, ::nameOf) {
                onChange(plan.copy(routines = plan.routines + (task.id to it)))
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    MainButton(t("Importar", "Import"), enabled = made.isNotEmpty()) {
        val isFirst = store.imported.isEmpty()
        store.import(made)
        ui.nav.open(Tab.TODAY)
        // Whoever comes from Todoist has not seen the examples.
        if (isFirst && store.missingAreas().isNotEmpty()) ui.nav.open(Route.ExampleAreas)
        ui.offerUndo(t("Importado", "Imported"), store::undoImport)
    }
}

@Composable
private fun <T> ChoiceRow(
    name: String,
    value: T,
    options: List<T>,
    nameOf: (T) -> String,
    title: String = name,
    helpOf: (T) -> String? = { null },
    onChoose: (T) -> Unit,
) {
    var isChoosing by remember { mutableStateOf(false) }
    ValueRow(name, nameOf(value)) { isChoosing = true }
    if (isChoosing) {
        ListDialog(title, { isChoosing = false }) {
            for (option in options) OptionRow(nameOf(option), helpOf(option)) {
                isChoosing = false
                onChoose(option)
            }
        }
    }
}

private val PROJECTS = ProjectAs.entries

private val LABELS = listOf(LabelAs.ATag, LabelAs.AnArea, LabelAs.Nothing) + Importance.entries.map(LabelAs::Level) +
    listOf(5, 15, 30, 60).map(LabelAs::Minutes) + LabelAs.WeekWindow

private fun nameOf(what: ProjectAs) = when (what) {
    ProjectAs.AREA -> t("Un área", "An area")
    ProjectAs.PROJECT -> t("Un proyecto", "A project")
    ProjectAs.ONLY_TASKS -> t("Solo sus tareas", "Only its tasks")
    ProjectAs.NOTHING -> t("No importar", "Do not import")
}

private fun helpOf(what: ProjectAs) = when (what) {
    ProjectAs.AREA -> t("Una parte de tu vida que no se termina, como Salud.", "A part of your life that never finishes, such as Health.")
    ProjectAs.PROJECT -> t("Algo que se termina, como Preparar un viaje.", "Something that finishes, such as Preparing a trip.")
    ProjectAs.ONLY_TASKS -> t("Era solo una lista, como Rutinas. Sus tareas quedan sin sitio.", "It was only a list, such as Routines. Its tasks have no place.")
    ProjectAs.NOTHING -> null
}

private fun nameOf(what: RoutineAs) = when (what) {
    RoutineAs.HABIT -> t("Hábito", "Habit")
    RoutineAs.WAITS -> t("Tarea que vuelve", "Task that comes back")
    RoutineAs.AVOID -> t("Algo que evitar", "Something to avoid")
}

private fun nameOf(what: LabelAs) = when (what) {
    LabelAs.ATag -> t("Una etiqueta", "A tag")
    LabelAs.AnArea -> t("Un área", "An area")
    LabelAs.Nothing -> t("Nada, no importar", "Nothing, do not import")
    LabelAs.WeekWindow -> t("Cualquier día de la semana", "Any day of the week")
    is LabelAs.Level -> usualName(what.importance)
    is LabelAs.Minutes -> duration(what.minutes)
}
