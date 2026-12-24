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
import gtd.core.Importance
import gtd.core.Prize
import gtd.core.Project
import gtd.core.Settings
import gtd.core.Status
import gtd.core.Tag
import gtd.core.Direction
import gtd.core.routineFor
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
                Column {
                    OptionRow(nameOf(entity).orEmpty()) {
                        ui.nav.open(
                            when (entity) {
                                is Action -> Route.EditAction(entity.id)
                                is Capture -> Route.Inbox
                                is Goal -> Route.ShowGoal(entity.id)
                                else -> Route.ShowPlace(entity.id)
                            },
                        )
                    }
                    Hint(kindOf(entity))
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
        for (entity in deleted) {
            OptionRow("${kindOf(entity)}: ${nameOf(entity)}") {
                ui.offerUndo(t("Recuperado", "Brought back"), store.save(entity))
            }
        }
    }
}

private val LICENSES = mapOf("gpl-3.0" to "GPL 3.0", "apache-2.0" to "Apache 2.0", "others" to null)

private fun nameOfLicense(file: String) = LICENSES[file]?.let { t("Licencia ", "Licence ") + it } ?: t("Otras licencias", "Other licences")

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

private const val EVERY_DAY = 0

@Composable
fun SettingsScreen(ui: Ui) {
    val store = ui.store
    val settings = store.data.settings
    var isChoosingRoutine by remember { mutableStateOf(false) }
    var isChoosingHour by remember { mutableStateOf(false) }
    var isChoosingDay by remember { mutableStateOf(false) }
    var isChoosingCalendars by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Importance?>(null) }
    var showsDays by rememberSaveable { mutableStateOf(false) }
    var limitFor by remember { mutableStateOf<Int?>(null) }
    fun save(new: Settings) = store.save(new)
    val export = ui.platform.rememberFileSaver { saved ->
        ui.say(if (saved) t("Exportado", "Exported") else t("No se ha podido guardar", "It could not be saved"))
    }

    Page(ui, t("Ajustes", "Settings")) {
        GroupHeader(t("Ritmo", "Rhythm"), null)
        ValueRow(t("El día cambia a las", "The day changes at"), "${settings.changeHour}:00") { isChoosingHour = true }
        ValueRow(t("Revisión semanal", "Weekly review"), dayName(settings.reviewDay)) { isChoosingDay = true }
        Stepper(t("Resultados por plan", "Outcomes per plan"), settings.outcomesPerPlan, 1..7) { save(settings.copy(outcomesPerPlan = it)) }

        GroupHeader(t("Tiempo disponible", "Time available"), null)
        Hint(
            t(
                "Con un límite, la app avisa si un día no cabe: al dar tiempo, fecha o repetición a algo, y en la revisión.",
                "With a limit, the app tells you if a day does not fit: when giving something a time, a date or a repetition, and in the review.",
            ),
        )
        val limits = (1..7).map { settings.minutesPerDay[it] }.distinct()
        fun nameOf(limit: Int?) = limit?.let(::duration) ?: t("Sin límite", "No limit")
        ValueRow(t("Todos los días", "Every day"), limits.singleOrNull().let { if (limits.size > 1) t("Según el día", "Depends on the day") else nameOf(it) }) { limitFor = EVERY_DAY }
        GroupHeader(t("Cada día por separado", "Each day on its own"), null, showsDays) { showsDays = !showsDays }
        if (showsDays) for (day in 1..7) ValueRow(dayName(day).replaceFirstChar { it.uppercase() }, nameOf(settings.minutesPerDay[day])) { limitFor = day }

        GroupHeader(t("Aspecto en este teléfono", "Look on this phone"), null)
        Choices(
            listOf(
                Look.SYSTEM to t("Como el sistema", "Like the system"), Look.LIGHT to t("Claro", "Light"),
                Look.DARK to t("Oscuro", "Dark"), Look.BLACK to t("Negro puro", "Pure black"),
                Look.INK to t("Tinta electrónica", "Electronic ink"),
            ),
            { it == store.look }, store::changeLook,
        )
        if (store.look == Look.INK) Hint(t("Blanco y negro, sin efectos al tocar.", "Black and white, with no effects when touching."))

        ui.platform.language?.let { language ->
            // In both languages, so that it can be found from the wrong one.
            GroupHeader(t("Idioma en este teléfono (Language)", "Language on this phone (Idioma)"), null)
            Choices(LanguageChoice.entries.map { it to nameOf(it) }, { it == language.chosen }, language::choose)
        }

        GroupHeader(t("Nombres de los niveles", "Names of the levels"), null)
        for (one in Importance.entries) ValueRow(usualName(one), store.nameOf(one)) { renaming = one }

        GroupHeader(t("Funciones opcionales", "Optional features"), null)
        ui.platform.calendar?.let { calendar ->
            val ask = calendar.rememberPermission { isAllowed ->
                store.showAppointments(isAllowed)
                if (!isAllowed) ui.say(t("Falta el permiso de calendario. Se da en los ajustes de Android.", "The calendar permission is missing. It is in the settings of Android."))
            }
            SwitchRow(
                t("Citas del día", "Appointments of the day"),
                t("Se leen del calendario de este teléfono y salen en Hoy. No se guardan ni se envían.", "They are read from the calendar of this phone and appear in Today. They are not stored or sent."),
                store.showsAppointments,
            ) { if (it) ask() else store.showAppointments(false) }
            if (store.showsAppointments) ValueRow(t("Calendarios", "Calendars"), t("Elegir", "Choose")) { isChoosingCalendars = true }
            if (isChoosingCalendars) CalendarsDialog(ui, calendar) { isChoosingCalendars = false }
        }
        ui.platform.reminders?.let { ReminderSettings(ui, it) }
        SwitchRow(
            t("Tarea del día", "Task of the day"), t("Hoy propone elegir una.", "Today offers to choose one."), settings.taskOfTheDay,
        ) { save(settings.copy(taskOfTheDay = it)) }
        if (settings.taskOfTheDay) {
            ValueRow(
                t("Rutina que se marca con ella", "Routine that is marked with it"),
                store.data.actions[settings.taskRoutine]?.name ?: t("Ninguna", "None"),
            ) { isChoosingRoutine = true }
        }
        SwitchRow(
            t("Objetivos", "Goals"),
            t("Si los apagas dejan de verse, pero no se borran.", "If you turn them off they are hidden, not deleted."),
            settings.goals,
        ) { save(settings.copy(goals = it)) }
        SwitchRow(
            t("Atributos", "Attributes"),
            t("Lo que haces puede sumar a cosas como Fuerza o Sabiduría. Se ven en Revisión.", "What you do can add to things such as Strength or Wisdom. They are in Review."),
            settings.attributes,
        ) { save(settings.copy(attributes = it)) }
        SwitchRow(
            t("Monedas y recompensas", "Coins and rewards"),
            t("Lo que haces puede dar monedas, para canjearlas por algo que elijas tú.", "What you do can give coins, to exchange for something you choose."),
            settings.coins,
        ) { save(settings.copy(coins = it)) }
        if (settings.attributes || settings.coins) {
            SwitchRow(
                t("Penalizaciones", "Penalties"),
                t("Permite que no hacer algo reste. Se elige en cada acción.", "Lets missing something take away. It is chosen in each action."),
                settings.penalties,
            ) { save(settings.copy(penalties = it)) }
        }

        val widgets = ui.platform.widgets?.looks?.keys.orEmpty().toList()
        widgets.forEachIndexed { i, id ->
            OptionRow(t("Aspecto del widget", "Look of the widget") + if (widgets.size > 1) " ${i + 1}" else "") { ui.nav.open(Route.LookOfWidget(id)) }
        }

        GroupHeader(t("Datos", "Data"), null)
        if (ui.platform.sync != null) OptionRow(t("Sincronización y copias", "Synchronisation and copies")) { ui.nav.open(Route.Sync) }
        if (ui.platform.tasks?.view?.isPossible == true) OptionRow(t("Tareas en Nextcloud", "Tasks in Nextcloud")) { ui.nav.open(Route.Tasks) }
        OptionRow(t("Importar de Todoist", "Import from Todoist")) { ui.nav.open(Route.Import) }
        OptionRow(t("Exportar sin cifrar", "Export without encryption")) {
            export("urdimbre-${store.today}.json") { exportText(store.data).encodeToByteArray() }
        }
        Hint(
            t(
                "Un archivo legible con todo, para usarlo fuera de la app. Cualquiera que lo abra podrá leerlo.",
                "A readable file with everything, to use it outside the app. Whoever opens it can read it.",
            ),
        )
        OptionRow(t("Etiquetas", "Tags")) { ui.nav.open(Route.Tags) }
        OptionRow(t("Papelera", "Trash")) { ui.nav.open(Route.Trash) }

        GroupHeader(t("Acerca de", "About"), null)
        Hint(t("Versión ", "Version ") + ui.platform.version)
        Hint(t("Software libre, con licencia GPL 3.0 o posterior.", "Free software, under the GPL 3.0 or later."))
        if (ui.platform.keepsClosings) OptionRow(t("Cierres inesperados", "Unexpected closings")) { ui.nav.open(Route.Closings) }
        for (file in LICENSES.keys) OptionRow(nameOfLicense(file)) { ui.nav.open(Route.License(file)) }
    }

    if (isChoosingRoutine) {
        val routines = store.data.actions.values.filter { it.routineFor(store.today)?.direction == Direction.DO && it.statusAt(store.today) == Status.ACTIVE }
        RoutineOfTheTaskDialog(ui, routines.sortedBy { it.name.lowercase() }, { isChoosingRoutine = false }) { save(settings.copy(taskRoutine = it?.id.orEmpty())) }
    }
    if (isChoosingHour) {
        ListDialog(t("El día cambia a las", "The day changes at"), { isChoosingHour = false }) {
            for (hour in 0..8) {
                OptionRow("$hour:00") {
                    save(settings.copy(changeHour = hour))
                    store.refreshDay()
                    isChoosingHour = false
                }
            }
        }
    }
    if (isChoosingDay) {
        ListDialog(t("Revisión semanal", "Weekly review"), { isChoosingDay = false }) {
            for (day in 1..7) {
                OptionRow(dayName(day)) {
                    save(settings.copy(reviewDay = day))
                    isChoosingDay = false
                }
            }
        }
    }
    renaming?.let { one ->
        AskDialog(
            usualName(one), settings.importanceNames[one.name].orEmpty(), canBeEmpty = true,
            help = t("Si lo dejas vacío, vuelve el de siempre.", "If you leave it empty, the usual one comes back."), onClose = { renaming = null },
        ) { save(settings.copy(importanceNames = if (it.isBlank()) settings.importanceNames - one.name else settings.importanceNames + (one.name to it))) }
    }
    limitFor?.let { day ->
        AskDialog(
            if (day == EVERY_DAY) t("Minutos para cada día", "Minutes for each day") else t("Minutos para el ${dayName(day)}", "Minutes for ${dayName(day)}"),
            settings.minutesPerDay[day]?.toString().orEmpty(), isNumber = true, canBeEmpty = true, suffix = "min",
            onClose = { limitFor = null },
        ) { answer ->
            val minutes = readNumber(answer)?.toInt()?.takeIf { it > 0 }
            val days = if (day == EVERY_DAY) (1..7).toList() else listOf(day)
            save(settings.copy(minutesPerDay = if (minutes == null) settings.minutesPerDay - days.toSet() else settings.minutesPerDay + days.associateWith { minutes }))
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
        val first = (store.data.areas.values.maxOfOrNull { it.order } ?: 0.0) + 1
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
