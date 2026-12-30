// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
    var isRestAsked by remember { mutableStateOf(false) }
    ModalNavigationDrawer(
        drawerContent = {
            // Each part of the menu keeps away from the bars of the system by itself, so that its colour reaches the edge.
            ModalDrawerSheet(Modifier.width(300.dp), drawerContainerColor = MaterialTheme.colorScheme.background, windowInsets = WindowInsets(0, 0, 0, 0)) {
                // Closed, it is not there for whoever has the screen read aloud either.
                if (nav.isMenuOpen || drawer.currentValue == DrawerValue.Open) MenuContent(ui) {
                    nav.isMenuOpen = false
                    isRestAsked = true
                }
            }
        },
        drawerState = drawer,
        // The sides of the screen belong to going back in Android, and to the months in the calendar.
        gesturesEnabled = nav.isMenuOpen,
        content = content,
    )
    if (isRestAsked) RestDialog(ui) { isRestAsked = false }
}

/** Only the areas move, however many they are: what is below them is always in sight. */
@Composable
private fun MenuContent(ui: Ui, onRest: () -> Unit) = BoxWithConstraints {
    val insets = DrawerDefaults.windowInsets
    val top = Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
    if (maxHeight >= MIN_HEIGHT) Column(Modifier.fillMaxSize()) {
        Column(top.weight(1f).padding(top = 12.dp)) { MenuAreas(ui, Modifier.verticalScroll(rememberScrollState())) }
        MenuTools(ui, onRest)
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // In a window this low, what is fixed would leave no place for the areas.
        Column(top) { MenuAreas(ui, Modifier) }
        MenuTools(ui, onRest)
    }
}

private val MIN_HEIGHT = 340.dp

@Composable
private fun MenuAreas(ui: Ui, modifier: Modifier) {
    val store = ui.store
    val data = store.data
    val counts = remember(data, store.today) { data.activeByArea(store.today) }
    val areas = remember(data, store.today) { data.tree(withProjects = false).filter { it.place is Area && it.place.statusAt(store.today) != Status.CLOSED } }
    val loose = data.countLoose()
    val hasList = areas.isNotEmpty() || loose > 0
    // What is written down is that they are folded, because they begin open.
    val isOpen = FOLDED !in store.openGroups
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(role = Role.Button, onClickLabel = t("Ver también proyectos y objetivos", "See projects and goals too")) { ui.nav.open(Route.Areas) }
                .heightIn(min = 52.dp).padding(start = 20.dp, end = if (hasList) 0.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                areasText(), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            )
            if (!hasList) ForwardIcon()
        }
        if (hasList) IconButton(
            { store.toggleGroup(FOLDED) },
            Modifier.padding(end = 8.dp).semantics { contentDescription = if (isOpen) t("Plegar las áreas", "Fold the areas") else t("Desplegar las áreas", "Unfold the areas") },
        ) { ExpandIcon(isOpen) }
    }
    if (isOpen) Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        for (one in areas) MenuRow(one.place.name, counts[one.place.id]?.toString(), one.depth) { ui.nav.open(Route.ShowPlace(one.place.id)) }
        if (loose > 0) MenuRow(nameOfPlace(null), "$loose") { ui.nav.open(Route.Loose) }
    }
}

private const val FOLDED = "menuAreasFolded"

@Composable
private fun MenuTools(ui: Ui, onRest: () -> Unit) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    val insets = DrawerDefaults.windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)
    Column(Modifier.windowInsetsPadding(insets).padding(vertical = 8.dp)) {
        ToolRow(t("Buscar", "Search"), { SearchIcon() }) { ui.nav.open(Route.Search) }
        ToolRow(if (ui.store.resting == null) t("Descansar", "Rest") else t("Cambiar el descanso", "Change the rest"), { RestIcon() }, onRest)
        ToolRow(t("Ajustes", "Settings"), { SettingsIcon() }) { ui.nav.open(Route.Settings) }
    }
}

@Composable
private fun ToolRow(name: String, icon: @Composable () -> Unit, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary, icon)
    Text(name, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun MenuRow(name: String, count: String?, depth: Int = 0, onClick: () -> Unit) = Row(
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
