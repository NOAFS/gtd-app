// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Status
import gtd.core.countLoose
import gtd.core.log.Snapshot
import gtd.core.tree
import kotlinx.datetime.LocalDate

private enum class MenuQuestion { AREA, REST, DATE }

/** The button of the menu, which each tab has before its title. */
@Composable
internal fun MenuButton(ui: Ui) =
    IconButton({ ui.nav.isMenuOpen = true }, Modifier.padding(start = 4.dp).semantics { contentDescription = t("Más opciones", "More options") }) { MenuIcon() }

/** The title of a tab, with the menu. */
@Composable
internal fun TabTitle(ui: Ui, tab: Tab, actions: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    MenuButton(ui)
    Text(nameOf(tab), Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    actions()
}

/** The menu slides over a part of [content], from the side where its button is. */
@Composable
internal fun WithSideMenu(ui: Ui, content: @Composable () -> Unit) {
    val nav = ui.nav
    val drawer = rememberDrawerState(DrawerValue.Closed) {
        if (it == DrawerValue.Closed) nav.isMenuOpen = false
        true
    }
    LaunchedEffect(nav.isMenuOpen) { if (nav.isMenuOpen) drawer.open() else drawer.close() }
    var asked by remember { mutableStateOf<MenuQuestion?>(null) }
    ModalNavigationDrawer(
        drawerContent = {
            ModalDrawerSheet(Modifier.width(300.dp), drawerContainerColor = MaterialTheme.colorScheme.background) {
                // Closed, it is not there for whoever has the screen read aloud either.
                if (nav.isMenuOpen || drawer.currentValue == DrawerValue.Open) MenuContent(ui) { asked = it }
            }
        },
        drawerState = drawer,
        // The sides of the screen belong to going back in Android, and to the months in the calendar.
        gesturesEnabled = nav.isMenuOpen,
        content = content,
    )
    val close = { asked = null }
    when (asked) {
        MenuQuestion.AREA -> AskNewArea(ui, close)
        MenuQuestion.REST -> RestDialog(ui, close)
        MenuQuestion.DATE -> DateDialog(ui.store.shownDay, onClose = close, onPick = ui::goTo)
        null -> Unit
    }
}

@Composable
private fun MenuContent(ui: Ui, ask: (MenuQuestion) -> Unit) = Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
    val store = ui.store
    val data = store.data
    val counts = remember(data, store.today) { data.activeByArea(store.today) }
    fun then(what: () -> Unit) {
        ui.nav.isMenuOpen = false
        what()
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = t("Ver también proyectos y objetivos", "See projects and goals too")) { ui.nav.open(Route.Areas) }
            .heightIn(min = 52.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            areasText(), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        )
        ForwardIcon()
    }
    for (one in remember(data, store.today) { data.tree(withProjects = false).filter { it.place is Area && it.place.statusAt(store.today) != Status.CLOSED } }) {
        MenuRow(one.place.name, counts[one.place.id]?.toString(), one.depth) { ui.nav.open(Route.ShowPlace(one.place.id)) }
    }
    val loose = data.countLoose()
    if (loose > 0) MenuRow(nameOfPlace(null), "$loose") { ui.nav.open(Route.Loose) }
    MenuRow(t("Nueva área", "New area")) { then { ask(MenuQuestion.AREA) } }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    MenuRow(t("Buscar", "Search")) { ui.nav.open(Route.Search) }
    if (ui.nav.tab == Tab.TODAY) {
        MenuRow(goToDateText()) { then { ask(MenuQuestion.DATE) } }
        MenuRow(if (store.isMinimumDay) t("Volver al día normal", "Back to a normal day") else t("Día mínimo", "Minimum day")) {
            then { store.setMinimumDay(!store.isMinimumDay) }
        }
    }
    if (store.resting == null) MenuRow(t("Descansar hasta…", "Rest until…")) { then { ask(MenuQuestion.REST) } }
    MenuRow(t("Ajustes", "Settings")) { ui.nav.open(Route.Settings) }
}

@Composable
private fun MenuRow(name: String, count: String? = null, depth: Int = 0, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = (20 + depth * 16).dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    if (count != null) Text(count, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** How much there is to do in each area, with that of its projects and goals but not that of the areas inside it. */
private fun Snapshot.activeByArea(today: LocalDate): Map<String, Int> = actionsInPlace
    .filter { it.statusAt(today) == Status.ACTIVE && (it.isRoutine || Agenda.isOpen(it, records)) }
    .mapNotNull { action -> action.place?.let { id -> areas[id] ?: placesAbove(id).firstOrNull { it is Area } }?.id }
    .groupingBy { it }.eachCount()

internal fun areasText() = t("Áreas", "Areas")
