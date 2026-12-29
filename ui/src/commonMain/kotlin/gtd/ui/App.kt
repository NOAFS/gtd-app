// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gtd.core.Done
import gtd.core.Pending
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** What every screen needs. */
class Ui(val store: AppStore, val nav: Navigator, val platform: Platform, private val scope: CoroutineScope) {
    val snackbar = SnackbarHostState()

    /** Says what has just been done and offers to undo it. */
    fun offerUndo(message: String, undo: Undo) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, t("Deshacer", "Undo"), duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun say(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    /** Takes away the offer to undo something, which can no longer be undone. */
    fun withdrawUndo() = snackbar.currentSnackbarData?.dismiss()

    /** What is being noted about an action, in a dialog over any screen. */
    var noting by mutableStateOf<Noting?>(null)

    /** Whether it has already been asked if this phone gives reminders, also if the person said nothing. */
    var hasOfferedReminders by mutableStateOf(false)

    /** The date and time chosen for what is being captured, while one looks at something else that is similar. */
    var dateAside: Pair<LocalDate?, LocalTime?> = null to null

    internal val calendarSeen = CalendarSeen()

    /** Completes [pending]. If it has something to note without a usual value, or with [notes], it asks first. */
    fun complete(pending: Pending, variant: String? = pending.variant, notes: Boolean = pending.action.asks, message: String? = null, startsAgain: Boolean = false) {
        val name = pending.action.name
        fun done(measures: Map<String, Double>, note: String) {
            val gain = store.gainOf(pending, store.shownDay).ifEmpty { null }?.let { ". $it" }.orEmpty()
            val undo = if (startsAgain) store.startReviewsAgain(pending, measures, note) else store.complete(pending, variant, measures = measures, note = note)
            offerUndo((message ?: t("$name, hecho", "$name, done")) + gain + nextReview(pending.action.id), undo)
        }
        if (!notes) done(pending.action.usualValues, "")
        else noting = Noting(pending.action, onSave = ::done)
    }

    private fun nextReview(id: String): String {
        val action = store.data.actions[id]?.takeIf { it.isSpaced(store.today) } ?: return ""
        val day = store.data.agenda.comesBack(action, store.today) ?: return ""
        return t(". Próximo repaso: ", ". Next review: ") + relativeDate(day, store.today)
    }

    /** Shows what was noted when [done] was, to change it or to take the whole back. */
    fun changeNoted(done: Done) {
        noting = Noting(done.action, done.measures, done.note, onUndo = { store.undo(done) }) { measures, note ->
            // The message that offers to undo the first mark would no longer find it.
            snackbar.currentSnackbarData?.dismiss()
            store.note(done, measures, note)
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)
}

@Composable
fun App(store: AppStore, nav: Navigator, platform: Platform = Platform.None) {
    val scope = rememberCoroutineScope()
    val ui = remember(store, nav) { Ui(store, nav, platform, scope) }
    val saved = rememberSaveableStateHolder()
    WhileVisible(store) {
        while (true) {
            store.refreshDay()
            delay(60_000)
        }
    }

    if (store.hasFailed) {
        Notice(
            t("No se ha guardado", "It has not been saved"),
            here(
                "El último cambio no se ha podido escribir. Lo anterior está a salvo. Comprueba que queda espacio en el teléfono.",
                "The last change could not be written. Everything before it is safe. Check that there is space left on the phone.",
            ),
            store::forgetFailure,
        )
    }

    ui.noting?.let { NotingDialog(it) { ui.noting = null } }
    nav.asked?.let { ConfirmAsked(ui, it) }

    val route = nav.route
    val isStarting = !store.hasStarted && route == null
    // Only from Today: whoever comes to write something down is not kept waiting.
    val canAsk = route == null && !isStarting && nav.tab == Tab.TODAY && store.shownDay == store.today && ui.noting == null && nav.asked == null
    val asks = canAsk && remember(store.data, store.today) { store.hasToAsk() }
    if (asks) LaunchedEffect(store.today) { nav.open(Route.Unmarked) }
    // While giving something a time or writing, its own screen asks, or it waits until one has finished. One question at a time.
    if (!isStarting && !asks && route !is Route.EditAction && route !is Route.Capture && route != Route.Unmarked && nav.asked == null) {
        val calendar = platform.calendar
        if (canAsk && store.offersAppointments && calendar != null) OfferAppointments(ui, calendar) else OfferReminders(ui)
    }
    WithSideMenu(ui) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                // Where one goes on with a button at the bottom, the message must not cover it.
                val hasButtons = route == Route.WeeklyReview || route is Route.MoveSeveral || route is Route.WideReview || route is Route.Concretize || route == Route.Unmarked
                SnackbarHost(ui.snackbar, Modifier.imePadding().padding(bottom = if (hasButtons) 112.dp else 0.dp))
            },
            floatingActionButton = {
                if (route == null && !isStarting) {
                    FloatingActionButton(
                        onClick = { nav.open(Route.Capture()) },
                        modifier = Modifier.semantics { contentDescription = t("Capturar", "Capture") },
                    ) { PlusIcon() }
                }
            },
            bottomBar = { if (route == null && !isStarting) Tabs(ui) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (isStarting) {
                    StartScreen(ui)
                } else {
                    // Each place keeps its own scroll and open groups while one goes further in and back.
                    val place = route?.toString() ?: nav.tab.name
                    saved.SaveableStateProvider(place) { key(place) { Content(ui, route) } }
                }
            }
        }
    }
}

@Composable
private fun Content(ui: Ui, route: Route?) = when (route) {
    null -> when (ui.nav.tab) {
        Tab.TODAY -> TodayScreen(ui)
        Tab.CALENDAR -> CalendarScreen(ui)
        Tab.NEXT -> NextScreen(ui)
        Tab.REVIEW -> ReviewScreen(ui)
    }
    is Route.Capture -> CaptureScreen(ui)
    Route.Inbox -> InboxScreen(ui)
    Route.Areas -> AreasScreen(ui)
    is Route.Clarify -> ClarifyScreen(ui, route.id)
    is Route.EditAction -> ActionScreen(ui, route.id)
    is Route.EditRoutine -> RoutineScreen(ui, route.id)
    is Route.ShowPlace -> PlaceScreen(ui, route.id)
    is Route.License -> LicenseScreen(ui, route.file)
    is Route.ComingDay -> ComingDayScreen(ui, route.day)
    Route.Unmarked -> UnmarkedScreen(ui)
    Route.Loose -> LooseScreen(ui)
    is Route.MoveSeveral -> MoveScreen(ui, route.from)
    is Route.Arrange -> ArrangeScreen(ui, route.place)
    Route.Stats -> StatsScreen(ui)
    is Route.PeriodStats -> PeriodStatsScreen(ui, route)
    is Route.AreaStats -> AreaStatsScreen(ui, route)
    is Route.History -> HistoryScreen(ui, route.id)
    Route.WeeklyReview -> WeeklyReviewScreen(ui)
    is Route.WideReview -> WideReviewScreen(ui, route.horizon)
    is Route.ShowGoal -> GoalScreen(ui, route.id)
    is Route.Concretize -> ConcretizeScreen(ui, route.id)
    Route.Attributes -> AttributesScreen(ui)
    Route.Prizes -> PrizesScreen(ui)
    Route.Search -> SearchScreen(ui)
    Route.Settings -> SettingsScreen(ui)
    is Route.SettingsOf -> SettingsPartScreen(ui, route.part)
    Route.Tags -> TagsScreen(ui)
    Route.Trash -> TrashScreen(ui)
    Route.Import -> ImportScreen(ui)
    Route.Sync -> SyncScreen(ui)
    Route.Copies -> CopiesScreen(ui)
    Route.Tasks -> TasksScreen(ui)
    Route.Days -> DaysScreen(ui)
    Route.Game -> GameScreen(ui)
    Route.StartLock -> StartLockScreen(ui)
    Route.TaskOrder -> TaskOrderScreen(ui)
    Route.Closings -> ClosingsScreen(ui)
    Route.ExampleAreas -> ExampleAreasScreen(ui)
    is Route.LookOfWidget -> WidgetLookScreen(ui, route.id, route.fromOutside)
}

@Composable
private fun Tabs(ui: Ui) = NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
    for (tab in Tab.entries) {
        NavigationBarItem(
            selected = tab == ui.nav.tab,
            onClick = {
                ui.nav.open(tab)
                if (tab == Tab.TODAY) ui.store.show(ui.store.today)
            },
            icon = {
                val waiting = if (tab == Tab.NEXT) ui.store.waiting else 0
                BadgedBox({
                    if (waiting > 0) {
                        Badge(
                            Modifier.semantics {
                                contentDescription = t("$waiting en la bandeja", "$waiting in the inbox")
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) { Text("$waiting") }
                    }
                }) { TabIcon(tab) }
            },
            // With large text it shrinks to fit instead of breaking the word.
            label = { Text(nameOf(tab), autoSize = TextAutoSize.StepBased(6.sp, 12.sp), maxLines = 1) },
        )
    }
}

fun nameOf(tab: Tab) = when (tab) {
    Tab.TODAY -> t("Hoy", "Today")
    Tab.CALENDAR -> t("Calendario", "Calendar")
    Tab.NEXT -> t("Siguientes", "Next")
    Tab.REVIEW -> t("Revisión", "Review")
}
