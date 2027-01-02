// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gtd.core.Area
import gtd.core.Goal
import gtd.core.Lasting
import gtd.core.Project
import gtd.core.Status
import gtd.core.areasIn
import gtd.core.goalsIn
import gtd.core.log.Snapshot
import gtd.core.movableFrom
import gtd.core.projectsIn
import kotlinx.datetime.LocalDate

/** What something in the tree is. Each has its [drawing], for whoever does not tell the colours apart. */
internal enum class Kind(val drawing: String) {
    AREA(FOLDER),
    GOAL("M6 21V4.5h12l-3 4 3 4H6"),
    PROJECT("M3.5 6.5 5 8l3-3M3.5 16.5 5 18l3-3M12 7h8.5M12 17h8.5"),
    ROUTINE("M20 12a8 8 0 1 1-2.5-5.8M18 2.5v4h-4"),
    /** Only a dot: there are many, and what matters in them is the name. */
    ACTION(""),
}

/** On a grid of 24 by 24, as the other drawings. */
private const val FOLDER = "M3 7a2 2 0 0 1 2-2h4l2 2.5h8a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"

private fun nameOf(kind: Kind) = when (kind) {
    Kind.AREA -> t("Área", "Area")
    Kind.GOAL -> t("Objetivo", "Goal")
    Kind.PROJECT -> t("Proyecto", "Project")
    Kind.ROUTINE -> t("Rutina", "Routine")
    Kind.ACTION -> t("Acción", "Action")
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
    val foldable = remember(branches) { branches.flatMap(::foldable) }
    val isAllFolded = store.openGroups.containsAll(foldable)
    val foldAll = if (isAllFolded) t("Abrir todo", "Unfold all") else t("Plegar todo", "Fold all")
    fun foldAll() = store.changeGroups(FOLDED, if (isAllFolded) emptyList() else foldable)
    // With large letters there would be no room left for the title.
    val isLarge = LocalDensity.current.fontScale > 1.3f
    // On a phone on its side there would be little room left for the tree.
    val isLow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 560.dp
    val list = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        TopBar(ui, t("Áreas en árbol", "Areas as a tree")) {
            if (foldable.isNotEmpty() && !isLarge) TextButton(::foldAll) { Text(foldAll) }
            MoreMenu {
                if (foldable.isNotEmpty() && isLarge) Item(foldAll, ::foldAll)
                Item(if (hasLines) t("Quitar las líneas", "Remove the lines") else t("Poner las líneas", "Show the lines")) { store.toggleGroup(PLAIN) }
            }
        }
        if (branches.isEmpty()) return@Column Empty(
            t("Todavía no hay nada", "There is nothing yet"),
            t("Aquí verás tus áreas con todo lo que hay en ellas.", "Here you will see your areas with everything in them."),
        )
        if (!isLow) {
            Legend(store)
            // It tells the legend, which stays, from what goes below it.
            HorizontalDivider(color = if (list.canScrollBackward) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, PaddingValues(top = 8.dp, bottom = 32.dp)) {
            if (isLow) item(key = "legend") { Legend(store) }
            itemsIndexed(lines, key = { _, it -> it.branch.id }) { i, line ->
                InBlock(line.goesOn.isEmpty(), lines.getOrNull(i + 1)?.goesOn.isNullOrEmpty(), below = 10.dp) { BranchRow(ui, line, hasLines) }
            }
        }
    }
}

private fun foldable(one: Branch): List<String> = if (one.inside.isEmpty()) emptyList() else one.inside.flatMap(::foldable) + folded(one.id)

/** What each mark is. Touching one hides what is of that kind; the areas are what holds the rest. */
@Composable
private fun Legend(store: AppStore) = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically,
) {
    for (kind in Kind.entries) {
        if (kind == Kind.GOAL && !store.data.settings.goals) continue
        val isShown = hidden(kind) !in store.openGroups
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).then(if (kind == Kind.AREA) Modifier else Modifier.toggleable(isShown, role = Role.Checkbox) { store.toggleGroup(hidden(kind)) })
                .heightIn(min = 44.dp).padding(horizontal = 4.dp).alpha(if (isShown) 1f else 0.5f),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            MarkAndName(store, kind, isShown)
        }
    }
}

@Composable
private fun MarkAndName(store: AppStore, kind: Kind, isShown: Boolean = true) {
    Mark(store, kind, isSmall = true, isNamed = false)
    Text(
        nameOf(kind), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textDecoration = if (isShown) null else TextDecoration.LineThrough,
    )
}

/** How the tree looks with each style, to choose one without leaving the settings. */
@Composable
internal fun TreeStyleChoice(store: AppStore) {
    Choices(TreeStyle.entries.map { it to nameOf(it) }, { it == store.treeStyle }, store::changeTreeStyle)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Arrangement.spacedBy(8.dp)) {
        for (kind in Kind.entries) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { MarkAndName(store, kind) }
    }
}

@Composable
private fun BranchRow(ui: Ui, line: TreeLine, hasLines: Boolean) {
    val one = line.branch
    val depth = line.goesOn.size
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val edge = lerp(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.outline, 0.25f)
    // In a wide window there are no blocks.
    val side = if (isWide) 20.dp else 12.dp
    Row(
        Modifier.fillMaxWidth().padding(top = if (depth == 0 && isWide) 8.dp else 0.dp).then(if (!hasLines) Modifier else Modifier.drawBehind {
            val middle = size.height / 2
            val half = MARK.toPx() / 2
            val gap = 2.dp.toPx()
            val bend = 8.dp.toPx()
            val stroke = Stroke(1.5.dp.toPx())
            fun x(level: Int) = (side + STEP * level).toPx() + half
            fun down(x: Float, from: Float, to: Float) = drawLine(edge, Offset(x, from), Offset(x, to), stroke.width)
            line.goesOn.forEachIndexed { level, goesOn -> if (goesOn) down(x(level), 0f, size.height) }
            if (depth > 0) drawPath(Path().apply {
                val x = x(depth - 1)
                // Where there is more below, its line is already there.
                moveTo(x, if (line.goesOn.last()) middle - bend else 0f)
                lineTo(x, middle - bend)
                quadraticTo(x, middle, x + bend, middle)
                lineTo(x(depth) - half - gap, middle)
            }, edge, style = stroke)
            if (line.isOpen) down(x(depth), middle + half + gap, size.height)
        }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = t("Abrir", "Open")) { ui.nav.open(routeOf(one)) }
                .heightIn(min = 36.dp).padding(start = side + STEP * depth, end = if (line.isFoldable) 0.dp else FOLD, top = 4.dp, bottom = 4.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Mark(ui.store, one.kind)
            Text(
                one.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (depth == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                fontWeight = if (one.kind == Kind.AREA) FontWeight.SemiBold else null,
                color = if (one.status == Status.ACTIVE) MaterialTheme.colorScheme.onSurface else quiet,
            )
            if (one.status != Status.ACTIVE) Text(nameOf(one.status), style = MaterialTheme.typography.bodySmall, color = quiet)
            if (one.canHold) Text(
                "${one.count}", Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).widthIn(min = 24.dp).padding(horizontal = 7.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelMedium, color = quiet, textAlign = TextAlign.Center,
            )
        }
        if (line.isFoldable) {
            val open = if (line.isOpen) 90f else 0f
            // Electronic ink would leave a trace of each step.
            val turn by animateFloatAsState(open, if (ui.store.look == Look.INK) snap() else tween(150))
            Box(
                Modifier.size(FOLD, 36.dp).clickable(role = Role.Button) { ui.store.toggleGroup(folded(one.id)) }
                    .semantics { contentDescription = if (line.isOpen) t("Plegar ${one.name}", "Fold ${one.name}") else t("Desplegar ${one.name}", "Unfold ${one.name}") },
                Alignment.Center,
            ) { Box(Modifier.size(18.dp).graphicsLayer { rotationZ = turn }, propagateMinConstraints = true) { CompositionLocalProvider(LocalContentColor provides quiet) { ForwardIcon() } } }
        }
    }
}

private fun routeOf(one: Branch) = when (one.kind) {
    null -> Route.Loose
    Kind.AREA, Kind.PROJECT -> Route.ShowPlace(one.id)
    Kind.GOAL -> Route.ShowGoal(one.id)
    Kind.ROUTINE, Kind.ACTION -> Route.EditAction(one.id)
}

/** What tells a [kind] from the others, with its name for whoever does not see it. What has no place has a folder, or a bar, that is not there. */
@Composable
internal fun Mark(store: AppStore, kind: Kind?, isSmall: Boolean = false, isNamed: Boolean = true) {
    val named = if (isNamed && kind != null) Modifier.semantics { contentDescription = nameOf(kind) } else Modifier
    // Electronic ink has only the drawings.
    val isInk = store.look == Look.INK
    val style = if (isInk) null else store.treeStyle
    val tint = tintOf(style, kind, store.look.isDark(), store.accent)
    if (style == TreeStyle.BAR) return Canvas(named.size(if (isSmall) 4.dp else 5.dp, if (isSmall) 14.dp else 24.dp)) {
        val line = 1.dp.toPx()
        if (kind != null) drawRoundRect(tint.front, cornerRadius = CornerRadius(size.width / 2))
        else drawRoundRect(tint.front, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(size.width / 2), Stroke(line))
    }
    val front = if (isInk) MaterialTheme.colorScheme.onSurface else tint.front
    val path = remember(kind) { PathParser().parsePathString(kind?.drawing ?: FOLDER).toPath() }
    Canvas(named.size(if (isSmall) 16.dp else MARK)) {
        val whole = size.width
        if (kind == Kind.ACTION) return@Canvas drawCircle(front, whole * 0.1f)
        if (!isInk) drawRoundRect(tint.back, cornerRadius = CornerRadius(whole / 3))
        // Without the colour behind, the drawing can be larger.
        val drawn = whole * if (isInk) 0.8f else 0.64f
        translate((whole - drawn) / 2, (whole - drawn) / 2) {
            scale(drawn / 24, Offset.Zero) {
                val dashes = if (kind == null) PathEffect.dashPathEffect(floatArrayOf(3f, 4.4f)) else null
                drawPath(path, front, style = Stroke(2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashes))
            }
        }
    }
}

private val STEP = 25.dp
private val MARK = 24.dp
private val FOLD = 44.dp

private const val LOOSE = "loose"
private const val PLAIN = "treePlain"
private const val FOLDED = "treeFolded:"
private fun folded(id: String) = FOLDED + id
private fun hidden(kind: Kind) = "treeHidden:$kind"
