// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gtd.core.Agenda
import gtd.core.Area
import gtd.core.Status
import gtd.core.countLoose
import gtd.core.log.Snapshot
import gtd.core.tree
import kotlinx.datetime.LocalDate

/** The button of the menu, which each tab has before its title. With the menu always in sight there is none. */
@Composable
internal fun MenuButton(ui: Ui) =
    if (LocalLayout.current != Layout.NARROW) Spacer(Modifier.width(16.dp))
    else IconButton({ ui.nav.isMenuOpen = true }, Modifier.padding(start = 4.dp).semantics { contentDescription = t("Más opciones", "More options") }) { MenuIcon() }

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

/** The menu slides over a part of [content], from the side where its button is. As a panel, it is always beside it. */
@Composable
internal fun WithSideMenu(ui: Ui, isPanel: Boolean, content: @Composable () -> Unit) {
    val nav = ui.nav
    // A new one when the size of everything changes: the same one would take the place where it was for that of being open.
    val drawer = key(LocalDensity.current.density) {
        rememberDrawerState(if (nav.isMenuOpen) DrawerValue.Open else DrawerValue.Closed) {
            if (it == DrawerValue.Closed) nav.isMenuOpen = false
            true
        }
    }
    LaunchedEffect(isPanel) { if (isPanel) nav.isMenuOpen = false }
    LaunchedEffect(nav.isMenuOpen, drawer) { if (nav.isMenuOpen) drawer.open() else drawer.close() }
    var isRestAsked by remember { mutableStateOf(false) }
    ModalNavigationDrawer(
        drawerContent = {
            // Each part of the menu keeps away from the bars of the system by itself, so that its colour reaches the edge.
            ModalDrawerSheet(Modifier.width(300.dp), drawerContainerColor = MaterialTheme.colorScheme.background, windowInsets = WindowInsets(0, 0, 0, 0)) {
                // Closed, it is not there for whoever has the screen read aloud either.
                if (nav.isMenuOpen || drawer.currentValue == DrawerValue.Open) MenuContent(ui, isPanel = false) {
                    nav.isMenuOpen = false
                    isRestAsked = true
                }
            }
        },
        drawerState = drawer,
        // The sides of the screen belong to going back in Android, and to the months in the calendar.
        gesturesEnabled = nav.isMenuOpen,
    ) {
        Row {
            if (isPanel) {
                Surface(Modifier.width(menuWidth()), color = panelColor(), contentColor = MaterialTheme.colorScheme.onSurface) { MenuContent(ui, isPanel = true) { isRestAsked = true } }
                if (panelColor() == MaterialTheme.colorScheme.background) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            // What the panel has already left for the bars of the system is not left again beside it.
            val used = if (isPanel) DrawerDefaults.windowInsets.only(WindowInsetsSides.Start) else WindowInsets(0, 0, 0, 0)
            Box(Modifier.weight(1f).consumeWindowInsets(used)) { content() }
        }
    }
    if (isRestAsked) RestDialog(ui) { isRestAsked = false }
}

/** Only the areas move, however many they are: what is below them is always in sight. */
@Composable
private fun MenuContent(ui: Ui, isPanel: Boolean, onRest: () -> Unit) = BoxWithConstraints {
    val insets = DrawerDefaults.windowInsets
    val top = Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
    if (maxHeight >= if (isPanel) MIN_HEIGHT + 260.dp else MIN_HEIGHT) Column(Modifier.fillMaxSize()) {
        Column(top.weight(1f).padding(top = 12.dp)) {
            if (isPanel) MenuTabs(ui)
            MenuAreas(ui, isPanel, Modifier.verticalScroll(rememberScrollState()))
        }
        if (isPanel) PanelTools(ui, onRest) else MenuTools(ui, onRest)
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // In a window this low, what is fixed would leave no place for the areas.
        Column(top) {
            if (isPanel) MenuTabs(ui)
            MenuAreas(ui, isPanel, Modifier)
        }
        if (isPanel) PanelTools(ui, onRest) else MenuTools(ui, onRest)
    }
}

private val MIN_HEIGHT = 340.dp

/** Larger letters get some more, so that the names of the tabs are not broken. */
@Composable
internal fun menuWidth() = 232.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)

/** A little apart from the background, on the side that leaves the list in front. */
@Composable
private fun panelColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.background.luminance() < 0.5f) lerp(colors.background, Color.Black, 0.15f) else colors.surfaceContainer
}

/** In the panel, what a phone has at the bottom: writing something down, and the tabs. */
@Composable
private fun MenuTabs(ui: Ui) = Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
    Button(
        { ui.nav.open(Route.Capture()) },
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).heightIn(min = 44.dp), shape = MaterialTheme.shapes.medium,
    ) {
        PlusIcon()
        Text(t("Capturar", "Capture"), Modifier.padding(start = 8.dp))
    }
    for (tab in Tab.entries) {
        val isHere = ui.nav.listRoute == null && tab == ui.nav.tab
        val waiting = if (tab == Tab.NEXT) ui.store.waiting else 0
        Row(
            Modifier.fillMaxWidth().here(isHere).selectable(isHere, role = Role.Tab) { ui.choose(tab) }.heightIn(min = 40.dp).padding(horizontal = 20.dp - HERE_MARGIN),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            CompositionLocalProvider(LocalContentColor provides if (isHere) MaterialTheme.colorScheme.primary else quiet) { TabIcon(tab) }
            Text(nameOf(tab), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (waiting > 0) Text(
                "$waiting", Modifier.semantics { contentDescription = t("$waiting en la bandeja", "$waiting in the inbox") },
                style = MaterialTheme.typography.bodyMedium, color = quiet,
            )
        }
    }
}

/** In the panel, the tools are only their drawings, in one line. */
@Composable
private fun PanelTools(ui: Ui, onRest: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
    val insets = DrawerDefaults.windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)
    Row(Modifier.fillMaxWidth().windowInsetsPadding(insets).padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.SpaceAround) {
        val isResting = ui.store.resting != null
        PanelTool(t("Buscar", "Search"), isAt(ui, Route.Search), { ui.nav.openAnew(Route.Search) }) { SearchIcon() }
        PanelTool(if (isResting) t("Cambiar el descanso", "Change the rest") else t("Descansar", "Rest"), isResting, onRest) { RestIcon() }
        PanelTool(t("Ajustes", "Settings"), isAt(ui, Route.Settings), { ui.nav.openAnew(Route.Settings) }) { SettingsIcon() }
    }
}

@Composable
private fun PanelTool(name: String, isOn: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) =
    IconButton(onClick, Modifier.semantics { contentDescription = name }) {
        CompositionLocalProvider(LocalContentColor provides if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, icon)
    }

/** Whether the panel is in sight and what is at its side is [route]. */
@Composable
private fun isAt(ui: Ui, route: Route) = LocalLayout.current != Layout.NARROW && ui.nav.listRoute == route

@Composable
private fun MenuAreas(ui: Ui, isPanel: Boolean, modifier: Modifier) {
    val store = ui.store
    val data = store.data
    val counts = remember(data, store.today) { data.activeByArea(store.today) }
    val areas = remember(data, store.today) { data.tree(withProjects = false).map { it.place }.filterIsInstance<Area>().filter { it.statusAt(store.today) != Status.CLOSED } }
    // Those inside one that is closed are at the first level, because that one is not here.
    val inside = remember(areas) { areas.map { it.id }.toSet().let { ids -> areas.groupBy { area -> area.parent?.takeIf { it in ids } } } }
    val loose = data.countLoose()
    val hasList = areas.isNotEmpty() || loose > 0
    var isChoosing by remember { mutableStateOf(false) }
    if (isChoosing) {
        Row(Modifier.heightIn(min = 52.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                t("Áreas a la vista", "Areas in sight"), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            )
            TextButton({ isChoosing = false }) { Text(t("Listo", "Done")) }
        }
        AreaList(modifier) {
            for (area in inside[null].orEmpty()) AreaBlock { AreaChoices(store, area, inside) }
            // Here also with nothing in it, because what is hidden stays hidden when something comes.
            AreaBlock { AreaChoice(store, null, nameOfPlace(null), 0) }
        }
        return
    }
    // What is written down is that they are folded, because they begin open.
    val isOpen = FOLDED !in store.openGroups
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(role = Role.Button, onClickLabel = t("Ver también proyectos y objetivos", "See projects and goals too")) { ui.nav.openAnew(Route.Areas) }
                .heightIn(min = if (isPanel) 40.dp else 52.dp).padding(start = if (isPanel) 20.dp else 24.dp, end = if (hasList) 0.dp else 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                areasText(), Modifier.weight(1f).semantics { heading() },
                style = if (isPanel) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                fontWeight = if (isPanel) null else FontWeight.SemiBold,
                color = if (isPanel) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
            if (!hasList) ForwardIcon()
        }
        if (hasList) IconButton(
            { isChoosing = true },
            Modifier.semantics { contentDescription = t("Elegir las áreas a la vista", "Choose the areas in sight") },
        ) { EyeIcon() }
        if (hasList) IconButton(
            { store.toggleGroup(FOLDED) },
            Modifier.padding(end = 12.dp).semantics { contentDescription = if (isOpen) t("Plegar las áreas", "Fold the areas") else t("Desplegar las áreas", "Unfold the areas") },
        ) { ExpandIcon(isOpen) }
    }
    // Hiding an area hides those inside it, and what is hidden does not count in the one above.
    val shown = inside.mapValues { (_, list) -> list.filter { hidden(it.id) !in store.openGroups } }
    if (isOpen && isPanel) return Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        for (area in shown[null].orEmpty()) PanelAreas(ui, area, shown, counts)
        if (loose > 0 && hidden(null) !in store.openGroups) PanelArea(nameOfPlace(null), loose, 0, isAt(ui, Route.Loose)) { ui.nav.openAnew(Route.Loose) }
    }
    if (isOpen) AreaList(modifier) {
        for (area in shown[null].orEmpty()) AreaBlock { AreaRows(ui, area, shown, counts) }
        if (loose > 0 && hidden(null) !in store.openGroups) AreaBlock { AreaRow(nameOfPlace(null), loose, 0) { ui.nav.openAnew(Route.Loose) } }
    }
}

@Composable
private fun AreaList(modifier: Modifier, content: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 2.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun AreaChoices(store: AppStore, area: Area, inside: Map<String?, List<Area>>, depth: Int = 0, isAboveShown: Boolean = true) {
    AreaChoice(store, area.id, area.name, depth, isAboveShown)
    val isShown = isAboveShown && hidden(area.id) !in store.openGroups
    for (one in inside[area.id].orEmpty()) AreaChoices(store, one, inside, depth + 1, isShown)
}

/** Whether the menu shows an area. It cannot be chosen while the one above it is hidden. */
@Composable
private fun AreaChoice(store: AppStore, id: String?, name: String, depth: Int, isAboveShown: Boolean = true) {
    val isShown = isAboveShown && hidden(id) !in store.openGroups
    Row(
        Modifier.fillMaxWidth().toggleable(isShown, enabled = isAboveShown, role = Role.Checkbox) { store.toggleGroup(hidden(id)) }
            .heightIn(min = 48.dp).padding(start = (12 + depth * 16).dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f),
            style = if (depth == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            color = if (isShown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Checkbox(isShown, null, enabled = isAboveShown)
    }
}

/** As with the folded ones, what is written down is that they are hidden, so that a new area shows. */
private fun hidden(id: String?) = "menuAreaHidden:${id.orEmpty()}"

/** An area with those inside it, so that one sees at a glance where each one ends. */
@Composable
private fun AreaBlock(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    // In black and white both backgrounds are the same, and then only a line can tell.
    val line = if (colors.surfaceContainer == colors.background) Modifier.border(1.dp, colors.outlineVariant, shape) else Modifier
    Column(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).then(line)) { content() }
}

@Composable
private fun AreaRows(ui: Ui, area: Area, inside: Map<String?, List<Area>>, counts: Map<String, Int>, depth: Int = 0) {
    val children = inside[area.id].orEmpty()
    val group = "$FOLDED:${area.id}"
    val isOpen = group !in ui.store.openGroups
    AreaRow(
        // Folded, it answers for what does not show.
        area.name, if (isOpen) counts[area.id] ?: 0 else countAll(area, inside, counts), depth,
        fold = if (children.isEmpty()) null else ({ FoldButton(area.name, isOpen) { ui.store.toggleGroup(group) } }),
    ) { ui.nav.openAnew(Route.ShowPlace(area.id)) }
    if (isOpen && children.isNotEmpty()) Column(Modifier.padding(bottom = if (depth == 0) 4.dp else 0.dp)) {
        for (one in children) AreaRows(ui, one, inside, counts, depth + 1)
    }
}

/** The same in the panel, where a smaller indent and no blocks leave it lighter. */
@Composable
private fun PanelAreas(ui: Ui, area: Area, inside: Map<String?, List<Area>>, counts: Map<String, Int>, depth: Int = 0) {
    val children = inside[area.id].orEmpty()
    val group = "$FOLDED:${area.id}"
    val isOpen = group !in ui.store.openGroups
    PanelArea(
        area.name, if (isOpen) counts[area.id] ?: 0 else countAll(area, inside, counts), depth, isAt(ui, Route.ShowPlace(area.id)),
        fold = if (children.isEmpty()) null else ({ FoldButton(area.name, isOpen, 32.dp) { ui.store.toggleGroup(group) } }),
    ) { ui.nav.openAnew(Route.ShowPlace(area.id)) }
    if (isOpen) for (one in children) PanelAreas(ui, one, inside, counts, depth + 1)
}

@Composable
private fun PanelArea(name: String, count: Int, depth: Int, isHere: Boolean, fold: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().here(isHere).clickable(role = Role.Button, onClick = onClick).heightIn(min = 36.dp).padding(start = 20.dp - HERE_MARGIN + 16.dp * depth, end = 20.dp - HERE_MARGIN),
    verticalAlignment = Alignment.CenterVertically,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name, Modifier.weight(1f, fill = false).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (depth == 0) MaterialTheme.colorScheme.onSurface else quiet,
        )
        CompositionLocalProvider(LocalContentColor provides quiet) { fold?.invoke() }
    }
    if (count > 0) Text("$count", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = quiet)
}

/** With those inside it, for when it answers for what does not show. */
private fun countAll(area: Area, inside: Map<String?, List<Area>>, counts: Map<String, Int>): Int =
    (counts[area.id] ?: 0) + inside[area.id].orEmpty().sumOf { countAll(it, inside, counts) }

@Composable
private fun AreaRow(name: String, count: Int, depth: Int, fold: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).heightIn(min = if (depth == 0) 44.dp else 40.dp)
            .padding(start = (12 + depth * 16).dp, end = if (fold == null) FOLD_WIDTH else 0.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f),
            style = if (depth == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            color = if (depth == 0) MaterialTheme.colorScheme.onSurface else quiet,
        )
        if (count > 0) Text("$count", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
    }
    fold?.invoke()
}

@Composable
private fun FoldButton(name: String, isOpen: Boolean, height: Dp = 44.dp, onClick: () -> Unit) = Box(
    Modifier.size(if (height < 44.dp) 32.dp else FOLD_WIDTH, height).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = if (isOpen) t("Plegar $name", "Fold $name") else t("Desplegar $name", "Unfold $name") },
    contentAlignment = Alignment.Center,
) { ExpandIcon(isOpen) }

private val FOLD_WIDTH = 48.dp

private const val FOLDED = "menuAreasFolded"

@Composable
private fun MenuTools(ui: Ui, onRest: () -> Unit) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    val insets = DrawerDefaults.windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)
    Column(Modifier.windowInsetsPadding(insets).padding(vertical = 8.dp)) {
        ToolRow(t("Buscar", "Search"), { SearchIcon() }) { ui.nav.openAnew(Route.Search) }
        ToolRow(if (ui.store.resting == null) t("Descansar", "Rest") else t("Cambiar el descanso", "Change the rest"), { RestIcon() }, onClick = onRest)
        ToolRow(t("Ajustes", "Settings"), { SettingsIcon() }) { ui.nav.openAnew(Route.Settings) }
    }
}

@Composable
private fun ToolRow(name: String, icon: @Composable () -> Unit, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary, icon)
    Text(name, style = MaterialTheme.typography.bodyLarge)
}

/** How much there is to do in each area, with that of its projects and goals but not that of the areas inside it. */
private fun Snapshot.activeByArea(today: LocalDate): Map<String, Int> = actionsInPlace
    .filter { it.statusAt(today) == Status.ACTIVE && (it.isRoutine || Agenda.isOpen(it, records)) }
    .mapNotNull { action -> action.place?.let { id -> areas[id] ?: placesAbove(id).firstOrNull { it is Area } }?.id }
    .groupingBy { it }.eachCount()

internal fun areasText() = t("Áreas", "Areas")
