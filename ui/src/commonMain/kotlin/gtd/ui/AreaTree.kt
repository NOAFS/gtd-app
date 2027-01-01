// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gtd.core.Area
import gtd.core.Goal
import gtd.core.Lasting
import gtd.core.Project
import gtd.core.Status
import gtd.core.goalsIn
import gtd.core.log.Snapshot
import gtd.core.movableFrom
import gtd.core.projectsIn
import gtd.core.areasIn
import kotlinx.datetime.LocalDate

/** What something in the tree is. Each has its colour and also its shape, for whoever does not tell the colours apart. */
internal enum class Kind(val light: Color, val dark: Color) {
    AREA(Color(0xFF2B6CB8), Color(0xFF8AB8F5)),
    GOAL(Color(0xFF8048B8), Color(0xFFCBA2F2)),
    PROJECT(Color(0xFFA86400), Color(0xFFF0B640)),
    ROUTINE(Color(0xFF0B7F72), Color(0xFF5CCBBB)),
    ACTION(Color(0xFFC9414F), Color(0xFFFF938A)),
}

private fun nameOf(kind: Kind) = when (kind) {
    Kind.AREA -> t("Área", "Area")
    Kind.GOAL -> t("Objetivo", "Goal")
    Kind.PROJECT -> t("Proyecto", "Project")
    Kind.ROUTINE -> t("Rutina", "Routine")
    Kind.ACTION -> t("Acción suelta", "Single action")
}

/** Something with what is inside it. Without a [kind], it is what has no place. */
internal class Branch(val kind: Kind?, val id: String, val name: String, val status: Status, val inside: List<Branch> = emptyList()) {
    /** How many actions and routines there are in it, however deep. */
    val count: Int = inside.sumOf { if (it.kind == Kind.ACTION || it.kind == Kind.ROUTINE) 1 else it.count }
    val canHold: Boolean get() = kind == null || kind == Kind.AREA || kind == Kind.PROJECT
}

/** Everything that is not done or closed. What was in a closed area goes where that area was, except its actions. */
internal fun Snapshot.branches(today: LocalDate): List<Branch> {
    val seen = HashSet<String>()
    fun isOpen(one: Lasting) = one.statusAt(today) != Status.CLOSED
    fun actions(place: String?) = movableFrom(place).filter { it.statusAt(today) != Status.CLOSED }
        .map { Branch(if (it.isRoutine) Kind.ROUTINE else Kind.ACTION, it.id, it.name, it.statusAt(today)) }
    fun goals(list: List<Goal>) = if (settings.goals) list.filter(::isOpen).map { Branch(Kind.GOAL, it.id, it.name, it.statusAt(today)) } else emptyList()
    fun projects(list: List<Project>) = list.filter(::isOpen).map { Branch(Kind.PROJECT, it.id, it.name, it.statusAt(today), actions(it.id)) }
    fun areas(list: List<Area>): List<Branch> = list.flatMap { area ->
        // Two phones may have put areas inside each other.
        if (!seen.add(area.id)) return@flatMap emptyList()
        val places = goals(goalsIn(area.id)) + projects(projectsIn(area.id))
        val deeper = areas(areasIn(area.id))
        if (isOpen(area)) listOf(Branch(Kind.AREA, area.id, area.name, area.statusAt(today), places + actions(area.id) + deeper)) else places + deeper
    }
    val ordered = areas.values.sortedBy { it.order }
    val placed = areas(ordered.filter { it.parent == null || it.parent !in areas }) + areas(ordered)
    val lost = goals(goals.values.filter { it.place == null || it.place !in areas }.sortedBy { it.order }) +
        projects(projects.values.filter { it.place == null || it.place !in areas }.sortedBy { it.order }) + actions(null)
    return if (lost.isEmpty()) placed else placed + Branch(null, LOOSE, nameOfPlace(null), Status.ACTIVE, lost)
}

/** One row. [goesOn] says, for each level down to its own, whether there is more below at that level. */
private class TreeLine(val branch: Branch, val goesOn: List<Boolean>, val isFoldable: Boolean, val isOpen: Boolean)

private fun linesOf(branches: List<Branch>, groups: Set<String>): List<TreeLine> {
    val found = ArrayList<TreeLine>()
    fun isShown(one: Branch) = one.kind == null || hidden(one.kind) !in groups
    fun add(one: Branch, goesOn: List<Boolean>) {
        val inside = one.inside.filter(::isShown)
        val isOpen = folded(one.id) !in groups
        found += TreeLine(one, goesOn, inside.isNotEmpty(), isOpen && inside.isNotEmpty())
        if (isOpen) inside.forEachIndexed { i, it -> add(it, goesOn + (i < inside.lastIndex)) }
    }
    for (one in branches) if (isShown(one)) add(one, emptyList())
    return found
}

/** Everything one has, each thing below the one it is in, as `tree` does with folders. */
@Composable
internal fun AreaTreeScreen(ui: Ui) {
    val store = ui.store
    val data = store.data
    val branches = remember(data, store.today) { data.branches(store.today) }
    val lines = remember(branches, store.openGroups) { linesOf(branches, store.openGroups) }
    val hasLines = PLAIN !in store.openGroups
    // On a phone on its side there would be little room left for the tree.
    val isLow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 560.dp
    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Áreas en árbol", "Areas as a tree")) {
            MoreMenu {
                Item(if (hasLines) t("Quitar las líneas", "Remove the lines") else t("Poner las líneas", "Show the lines")) { store.toggleGroup(PLAIN) }
            }
        }
        if (branches.isEmpty()) return@Column Empty(
            t("Todavía no hay nada", "There is nothing yet"),
            t("Aquí verás tus áreas con todo lo que hay en ellas.", "Here you will see your areas with everything in them."),
        )
        if (!isLow) Legend(store)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (isLow) item(key = "legend") { Legend(store) }
            item(key = "all") {
                FlowRow {
                    QuietButton(t("Abrir todo", "Unfold all")) { store.changeGroups(FOLDED, emptyList()) }
                    QuietButton(t("Plegar todo", "Fold all")) { store.changeGroups(FOLDED, branches.flatMap(::foldable)) }
                }
            }
            items(lines, key = { it.branch.id }) { BranchRow(ui, it, hasLines) }
        }
    }
}

private fun foldable(one: Branch): List<String> = if (one.inside.isEmpty()) emptyList() else one.inside.flatMap(::foldable) + folded(one.id)

/** What each mark is. Touching one hides what is of that kind; the areas are what holds the rest. */
@Composable
private fun Legend(store: AppStore) = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        for (kind in Kind.entries) {
            if (kind == Kind.GOAL && !store.data.settings.goals) continue
            if (kind == Kind.AREA) Row(Modifier.heightIn(min = 40.dp).padding(end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Mark(store, kind, isNamed = false)
                Text(nameOf(kind), style = MaterialTheme.typography.labelLarge)
            } else FilterChip(
                hidden(kind) !in store.openGroups, { store.toggleGroup(hidden(kind)) }, { Text(nameOf(kind)) }, leadingIcon = { Mark(store, kind, isNamed = false) },
            )
        }
    }
}

@Composable
private fun BranchRow(ui: Ui, line: TreeLine, hasLines: Boolean) {
    val one = line.branch
    val depth = line.goesOn.size
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val edge = MaterialTheme.colorScheme.outline
    Row(
        Modifier.fillMaxWidth().padding(top = if (depth == 0) 8.dp else 0.dp).then(if (!hasLines) Modifier else Modifier.drawBehind {
            val step = STEP.toPx()
            val middle = size.height / 2
            val half = MARK.toPx() / 2
            val gap = 3.dp.toPx()
            fun x(level: Int) = SIDE.toPx() + level * step + half
            fun draw(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(edge, Offset(x1, y1), Offset(x2, y2), 1.dp.toPx())
            line.goesOn.forEachIndexed { level, goesOn ->
                val isOwn = level == depth - 1
                if (goesOn) draw(x(level), 0f, x(level), size.height) else if (isOwn) draw(x(level), 0f, x(level), middle)
                if (isOwn) draw(x(level), middle, x(depth) - half - gap, middle)
            }
            if (line.isOpen) draw(x(depth), middle + half + gap, x(depth), size.height)
        }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = t("Abrir", "Open")) { ui.nav.open(routeOf(one)) }
                .heightIn(min = 40.dp).padding(start = SIDE + STEP * depth, end = if (line.isFoldable) 0.dp else FOLD, top = 4.dp, bottom = 4.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Mark(ui.store, one.kind)
            Text(
                one.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (one.canHold) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                fontWeight = if (one.kind == Kind.AREA) FontWeight.SemiBold else null,
                color = if (one.status == Status.ACTIVE) MaterialTheme.colorScheme.onSurface else quiet,
            )
            if (one.status != Status.ACTIVE) Text(nameOf(one.status), style = MaterialTheme.typography.bodySmall, color = quiet)
            if (one.canHold) Text("${one.count}", style = MaterialTheme.typography.bodyMedium, color = quiet)
        }
        if (line.isFoldable) Box(
            Modifier.size(FOLD, 40.dp).clickable(role = Role.Button) { ui.store.toggleGroup(folded(one.id)) }
                .semantics { contentDescription = if (line.isOpen) t("Plegar ${one.name}", "Fold ${one.name}") else t("Desplegar ${one.name}", "Unfold ${one.name}") },
            Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides quiet) { if (line.isOpen) MinusIcon() else PlusIcon() } }
    }
}

private fun routeOf(one: Branch) = when (one.kind) {
    null -> Route.Loose
    Kind.AREA, Kind.PROJECT -> Route.ShowPlace(one.id)
    Kind.GOAL -> Route.ShowGoal(one.id)
    Kind.ROUTINE, Kind.ACTION -> Route.EditAction(one.id)
}

/** The shape and colour of a [kind], with its name for whoever does not see it. */
@Composable
private fun Mark(store: AppStore, kind: Kind?, isNamed: Boolean = true) {
    val color = when {
        kind == null -> MaterialTheme.colorScheme.outline
        // Electronic ink has only the shapes.
        store.look == Look.INK -> MaterialTheme.colorScheme.onSurface
        else -> if (store.look.isDark()) kind.dark else kind.light
    }
    Canvas(Modifier.size(MARK).then(if (isNamed && kind != null) Modifier.semantics { contentDescription = nameOf(kind) } else Modifier)) {
        val u = size.width / 14
        fun shape(vararg points: Pair<Float, Float>) = drawPath(Path().apply {
            points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * u, y * u) else lineTo(x * u, y * u) }
            close()
        }, color)
        when (kind) {
            null -> drawRoundRect(color, Offset(2 * u, 2 * u), Size(10 * u, 10 * u), CornerRadius(2 * u), Stroke(1.5f * u))
            Kind.AREA -> drawRoundRect(color, Offset(1.5f * u, 1.5f * u), Size(11 * u, 11 * u), CornerRadius(2 * u))
            Kind.GOAL -> shape(7f to 0.5f, 13.5f to 7f, 7f to 13.5f, 0.5f to 7f)
            Kind.PROJECT -> shape(7f to 1f, 13.5f to 13f, 0.5f to 13f)
            Kind.ROUTINE -> drawCircle(color, 5.5f * u)
            Kind.ACTION -> drawRoundRect(color, Offset(0.5f * u, 4.5f * u), Size(13 * u, 5 * u), CornerRadius(2.5f * u))
        }
    }
}

private val SIDE = 20.dp
private val STEP = 22.dp
private val MARK = 14.dp
private val FOLD = 48.dp

private const val LOOSE = "loose"
private const val PLAIN = "treePlain"
private const val FOLDED = "treeFolded:"
private fun folded(id: String) = FOLDED + id
private fun hidden(kind: Kind) = "treeHidden:$kind"
