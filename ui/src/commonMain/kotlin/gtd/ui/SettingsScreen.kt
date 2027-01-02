// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import gtd.core.Direction
import gtd.core.Importance
import gtd.core.Settings
import gtd.core.Status
import gtd.core.routineFor

private fun nameOf(part: SettingsPart) = when (part) {
    SettingsPart.PLANNING -> t("Planificación", "Planning")
    // In both languages, so that it can be found from the wrong one.
    SettingsPart.LOOK -> t("Aspecto e idioma (Language)", "Look and language (Idioma)")
    SettingsPart.FEATURES -> t("Funciones", "Features")
    SettingsPart.DATA -> t("Datos y copias", "Data and copies")
    SettingsPart.ABOUT -> t("Acerca de", "About")
}

/** What is chosen, to know without going in. */
private fun summaryOf(part: SettingsPart, ui: Ui): String {
    val store = ui.store
    val settings = store.data.settings
    return when (part) {
        SettingsPart.PLANNING -> t("El día cambia a las ${settings.changeHour}:00", "The day changes at ${settings.changeHour}:00") + " · " +
            t("Revisión: ${dayName(settings.reviewDay)}", "Review: ${dayName(settings.reviewDay)}")
        SettingsPart.LOOK -> listOfNotNull(nameOf(store.look), nameOf(store.accent).takeIf { store.look != Look.INK }, ui.platform.language?.chosen?.takeIf { it != LanguageChoice.SYSTEM }?.let(::nameOf),
            ui.platform.zoom?.percent?.takeIf { it != ZoomControl.USUAL }?.let { t("$it %", "$it%") }).joinToString(" · ")
        SettingsPart.FEATURES -> listOfNotNull(
            t("Tarea del día", "Task of the day").takeIf { settings.taskOfTheDay },
            t("Pregunta al día siguiente", "Asks the next day").takeIf { settings.asksUnmarked },
            t("Avisos", "Reminders").takeIf { ui.platform.reminders != null && store.remindsHere == true },
            t("Citas", "Appointments").takeIf { ui.platform.calendar != null && store.showsAppointments },
            t("Objetivos", "Goals").takeIf { settings.goals },
            t("Atributos", "Attributes").takeIf { settings.attributes },
            t("Monedas", "Coins").takeIf { settings.coins },
        ).joinToString(" · ").ifEmpty { t("Ninguna encendida", "None turned on") }
        SettingsPart.DATA -> if (ui.platform.sync == null) t("Importar, exportar, papelera", "Import, export, trash") else t("Sincronizar, importar, exportar, papelera", "Synchronise, import, export, trash")
        SettingsPart.ABOUT -> t("Versión ", "Version ") + ui.platform.version
    }
}

@Composable
fun SettingsScreen(ui: Ui) = Page(ui, t("Ajustes", "Settings")) {
    NewBlock()
    for (part in SettingsPart.entries) OptionRow(nameOf(part), summaryOf(part, ui)) { ui.nav.open(Route.SettingsOf(part)) }
}

@Composable
fun SettingsPartScreen(ui: Ui, part: SettingsPart) = when (part) {
    SettingsPart.PLANNING -> PlanningSettings(ui)
    SettingsPart.LOOK -> LookSettings(ui)
    SettingsPart.FEATURES -> FeatureSettings(ui)
    SettingsPart.DATA -> DataSettings(ui)
    SettingsPart.ABOUT -> About(ui)
}

private const val EVERY_DAY = 0

@Composable
private fun PlanningSettings(ui: Ui) {
    val store = ui.store
    val settings = store.data.settings
    var isChoosingHour by remember { mutableStateOf(false) }
    var isChoosingDay by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Importance?>(null) }
    var showsDays by rememberSaveable { mutableStateOf(false) }
    var limitFor by remember { mutableStateOf<Int?>(null) }
    fun save(new: Settings) = store.save(new)

    Page(ui, nameOf(SettingsPart.PLANNING)) {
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

        GroupHeader(t("Nombres de los niveles", "Names of the levels"), null)
        for (one in Importance.entries) ValueRow(usualName(one), store.nameOf(one)) { renaming = one }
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
        TimeDialog(
            if (day == EVERY_DAY) t("Tiempo para cada día", "Time for each day") else t("Tiempo para el ${dayName(day)}", "Time for ${dayName(day)}"),
            settings.minutesPerDay[day], onClose = { limitFor = null },
        ) { minutes ->
            val days = if (day == EVERY_DAY) (1..7).toList() else listOf(day)
            save(settings.copy(minutesPerDay = if (minutes == null) settings.minutesPerDay - days.toSet() else settings.minutesPerDay + days.associateWith { minutes }))
        }
    }
}

private fun nameOf(look: Look) = when (look) {
    Look.SYSTEM -> t("Como el sistema", "Like the system")
    Look.LIGHT -> t("Claro", "Light")
    Look.DARK -> t("Oscuro", "Dark")
    Look.BLACK -> t("Negro puro", "Pure black")
    Look.INK -> t("Tinta electrónica", "Electronic ink")
}

@Composable
private fun LookSettings(ui: Ui) {
    val store = ui.store
    Page(ui, nameOf(SettingsPart.LOOK)) {
        Hint(here("Solo cambia en este teléfono.", "It only changes on this phone."))
        GroupHeader(t("Aspecto", "Look"), null)
        Choices(
            Look.entries.map { it to nameOf(it) },
            { it == store.look }, store::changeLook,
        )
        if (store.look == Look.INK) Hint(t("Blanco y negro, sin efectos al tocar.", "Black and white, with no effects when touching."))
        else {
            GroupHeader(t("Color de la app", "Colour of the app"), null)
            AccentChoice(store)
            GroupHeader(t("Áreas en árbol", "Areas as a tree"), null)
            TreeStyleChoice(store)
        }

        ui.platform.zoom?.let { zoom ->
            GroupHeader(t("Tamaño de la app", "Size of the app"), null)
            Hint(t("Hace más pequeño o más grande todo lo que se ve.", "It makes everything on the screen smaller or bigger.") +
                if (Language.isOnComputer) t(" También con Ctrl y las teclas +, - y 0.", " Also with Ctrl and the keys +, - and 0.") else "")
            Choices(ZoomControl.ALL.map { it to t("$it %", "$it%") }, { it == zoom.percent }, zoom::choose)
        }

        ui.platform.icon?.let {
            GroupHeader(t("Icono de la app", "Icon of the app"), null)
            IconChoice(it)
        }

        ui.platform.language?.let { language ->
            // In both languages, so that it can be found from the wrong one.
            GroupHeader(t("Idioma (Language)", "Language (Idioma)"), null)
            Choices(LanguageChoice.entries.map { it to nameOf(it) }, { it == language.chosen }, language::choose)
        }

        val widgets = ui.platform.widgets?.looks?.keys.orEmpty().toList()
        if (widgets.isNotEmpty()) GroupHeader(t("Pantalla de inicio", "Home screen"), null)
        widgets.forEachIndexed { i, id ->
            OptionRow(t("Aspecto del widget", "Look of the widget") + if (widgets.size > 1) " ${i + 1}" else "") { ui.nav.open(Route.LookOfWidget(id)) }
        }

        if (ui.platform.canHideInRecents) {
            GroupHeader(t("Privacidad", "Privacy"), null)
            SwitchRow(
                t("Ocultar en las apps recientes", "Hide in the recent apps"),
                t(
                    "Al cambiar de app se ve una pantalla vacía en vez de la última que tenías abierta.",
                    "When changing apps, an empty screen is shown instead of the last one you had open.",
                ),
                store.hidesInRecents, store::hideInRecents,
            )
        }
    }
}

@Composable
private fun FeatureSettings(ui: Ui) {
    val store = ui.store
    val settings = store.data.settings
    var isChoosingRoutine by remember { mutableStateOf(false) }
    var isChoosingCalendars by remember { mutableStateOf(false) }
    fun save(new: Settings) = store.save(new)

    Page(ui, nameOf(SettingsPart.FEATURES)) {
        GroupHeader(t("En Hoy", "In Today"), null)
        SwitchRow(
            t("Tarea del día", "Task of the day"), t("Hoy propone elegir una.", "Today offers to choose one."), settings.taskOfTheDay,
        ) { save(settings.copy(taskOfTheDay = it)) }
        if (settings.taskOfTheDay) {
            ValueRow(
                t("Rutina que se marca con ella", "Routine that is marked with it"),
                store.data.actions[settings.taskRoutine]?.name ?: t("Ninguna", "None"),
            ) { isChoosingRoutine = true }
            ValueRow(
                t("Proponer una según un orden", "Offer one by an order"),
                if (settings.taskOrder.isEmpty()) t("No", "No") else t("Sí", "Yes"),
            ) { ui.nav.open(Route.TaskOrder) }
        }
        SwitchRow(
            t("Subir antes lo que tiene margen", "Raise what has time left earlier"),
            t(
                "Lo que vale para varios días sale de «Con más margen» dos días antes de acabar: si acaba el domingo, el viernes. Apagado, sube el último día.",
                "What can be done on several days leaves “With more time” two days before it ends: if it ends on Sunday, on Friday. When it is off, it goes up on the last day.",
            ),
            settings.risesEarly,
        ) { save(settings.copy(risesEarly = it)) }
        SwitchRow(
            t("Preguntar por lo que quedó sin marcar", "Ask about what was not marked"),
            t(
                "Al abrir la app al día siguiente, pregunta si hiciste lo que terminaba ese día. Vale para todos tus dispositivos.",
                "On opening the app the next day, it asks whether you did what ended that day. It holds for all your devices.",
            ),
            settings.asksUnmarked, store::askUnmarked,
        )
        ui.platform.calendar?.let { calendar ->
            val ask = calendar.rememberPermission { isAllowed ->
                ui.showAppointments(calendar, isAllowed)
            }
            SwitchRow(
                t("Citas del día", "Appointments of the day"),
                calendar.source,
                store.showsAppointments,
            ) { if (it) ask() else store.showAppointments(false) }
            if (store.showsAppointments) ValueRow(t("Calendarios", "Calendars"), t("Elegir", "Choose")) { isChoosingCalendars = true }
            if (isChoosingCalendars) CalendarsDialog(ui, calendar) { isChoosingCalendars = false }
        }
        ui.platform.reminders?.let { ReminderSettings(ui, it) }

        GroupHeader(t("Objetivos y recompensas", "Goals and rewards"), null)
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
        ui.platform.game?.let { game ->
            OptionRow(
                t("Conexión con un juego", "Connection with a game"),
                if (game.view.step == GameStep.CONNECTED) game.view.name ?: t("Conectado", "Connected") else t("Apagada", "Off"),
            ) { ui.nav.open(Route.Game) }
        }
    }

    if (isChoosingRoutine) {
        val routines = store.data.actions.values.filter { it.routineFor(store.today)?.direction == Direction.DO && it.statusAt(store.today) == Status.ACTIVE }
        RoutineOfTheTaskDialog(ui, routines.sortedBy { it.name.lowercase() }, { isChoosingRoutine = false }) { save(settings.copy(taskRoutine = it?.id.orEmpty())) }
    }
}

@Composable
private fun DataSettings(ui: Ui) {
    val store = ui.store
    val export = ui.platform.rememberFileSaver { saved ->
        ui.say(if (saved) t("Exportado", "Exported") else t("No se ha podido guardar", "It could not be saved"))
    }
    Page(ui, nameOf(SettingsPart.DATA)) {
        if (ui.platform.sync != null) GroupHeader(t("Tu servidor", "Your server"), null)
        if (ui.platform.sync != null) OptionRow(t("Sincronización", "Synchronisation")) { ui.nav.open(Route.Sync) }
        fun state(isOn: Boolean) = if (isOn) t("Encendido", "On") else t("Apagado", "Off")
        ui.platform.tasks?.view?.takeIf { it.isPossible }?.let { OptionRow(t("Tareas en Nextcloud", "Tasks in Nextcloud"), state(it.isOn)) { ui.nav.open(Route.Tasks) } }
        ui.platform.days?.view?.takeIf { it.isPossible }?.let { OptionRow(t("Registro para otros programas", "Record for other programs"), state(it.isOn)) { ui.nav.open(Route.Days) } }

        ui.platform.copies?.let { copies ->
            GroupHeader(t("Copias", "Copies"), null)
            OptionRow(t("Copias de seguridad", "Backups"), t("Periódicas: ", "Periodic: ") + if (copies.view.plan != null) t("encendidas", "on") else t("apagadas", "off")) { ui.nav.open(Route.Copies) }
        }

        ui.platform.lock?.let { lock ->
            GroupHeader(t("Protección", "Protection"), null)
            OptionRow(lockName(), state(lock.isOn)) { ui.nav.open(Route.StartLock) }
        }

        GroupHeader(t("Traer y llevar", "Bring and take"), null)
        OptionRow(t("Importar de Todoist", "Import from Todoist")) { ui.nav.open(Route.Import) }
        OptionRow(
            t("Exportar sin cifrar", "Export without encryption"),
            t(
                "Un archivo legible con todo, para usarlo fuera de la app. Cualquiera que lo abra podrá leerlo.",
                "A readable file with everything, to use it outside the app. Whoever opens it can read it.",
            ),
        ) {
            export("urdimbre-${store.today}.json") { exportText(store.data).encodeToByteArray() }
        }

        GroupHeader(t("Ordenar", "Tidy up"), null)
        OptionRow(t("Etiquetas", "Tags")) { ui.nav.open(Route.Tags) }
        OptionRow(t("Papelera", "Trash"), t("Lo borrado en los últimos 30 días.", "What was deleted in the last 30 days.")) { ui.nav.open(Route.Trash) }
    }
}

@Composable
private fun About(ui: Ui) = Page(ui, nameOf(SettingsPart.ABOUT)) {
    Hint(t("Versión ", "Version ") + ui.platform.version)
    Hint(t("Software libre, con licencia GPL 3.0 o posterior.", "Free software, under the GPL 3.0 or later."))
    val browser = LocalUriHandler.current
    OptionRow(t("Política de privacidad", "Privacy policy"), t("Se abre en el navegador.", "It opens in the browser.")) {
        browser.openUri("https://github.com/NOAFS/urdimbre/blob/main/" + t("PRIVACIDAD.md", "PRIVACY.md"))
    }
    ui.platform.updates?.let { updates ->
        GroupHeader(t("Versiones nuevas", "New versions"), null)
        updates.newer?.let { new -> OptionRow(t("Descargar la $new", "Download $new"), t("Se abre en el navegador.", "It opens in the browser.")) { browser.openUri(updates.page) } }
        SwitchRow(
            t("Avisar de las versiones nuevas", "Tell about new versions"),
            t("Una vez al día pregunta a GitHub cuál es la última. No envía nada tuyo.", "Once a day it asks GitHub which is the latest. It sends nothing of yours."),
            updates.isOn, updates::turn,
        )
    }
    if (ui.platform.keepsClosings) {
        GroupHeader(t("Si algo falla", "If something fails"), null)
        OptionRow(t("Cierres inesperados", "Unexpected closings")) { ui.nav.open(Route.Closings) }
    }
    GroupHeader(t("Licencias", "Licences"), null)
    for (file in LICENSES.keys) OptionRow(nameOfLicense(file)) { ui.nav.open(Route.License(file)) }
}
