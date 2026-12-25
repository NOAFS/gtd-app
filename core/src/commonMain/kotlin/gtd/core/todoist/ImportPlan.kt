// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.todoist

import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.Direction
import gtd.core.Entity
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Origin
import gtd.core.Period
import gtd.core.Project
import gtd.core.Routine
import gtd.core.Step
import gtd.core.Tag
import kotlinx.datetime.LocalDate
import gtd.core.orderAfter

enum class ProjectAs { AREA, PROJECT, ONLY_TASKS, NOTHING }

enum class RoutineAs { HABIT, WAITS, AVOID }

/** What a label of Todoist becomes. */
sealed interface LabelAs {
    data object ATag : LabelAs
    /** Where a task lives when its list does not say it. */
    data object AnArea : LabelAs
    data object Nothing : LabelAs
    data object WeekWindow : LabelAs
    data class Level(val importance: Importance) : LabelAs
    data class Minutes(val minutes: Int) : LabelAs
}

/** The choices of an import, with a good guess for each one. */
data class ImportPlan(
    val data: TodoistData,
    val projects: Map<String, ProjectAs>,
    val labels: Map<String, LabelAs>,
    val routines: Map<String, RoutineAs>,
) {
    /** Creates everything on [today]. [existing] and [areas] are the tags and areas there already are. */
    fun build(today: LocalDate, existing: Collection<Tag>, areas: Collection<Area> = emptyList(), newId: () -> String): List<Entity> {
        val made = ArrayList<Entity>()
        val places = HashMap<String, String>()
        for (p in data.projects.sortedBy { it.order }) {
            // The person may have it already, from the start or from another import.
            areaLike(p, areas)?.let { places[p.id] = it.id } ?: when (projects[p.id]) {
                ProjectAs.AREA -> made += Area(newId(), p.name, order = p.order.toDouble()).also { places[p.id] = it.id }
                ProjectAs.PROJECT -> made += Project(newId(), p.name, today, order = p.order.toDouble()).also { places[p.id] = it.id }
                else -> Unit
            }
        }
        // Once all have an id, put each one inside its parent. A project can only be in an area.
        for ((i, one) in made.withIndex()) {
            val source = data.projects.first { places[it.id] == one.id }
            val parent = source.parentId?.takeIf { projects[it] == ProjectAs.AREA }?.let(places::get) ?: continue
            made[i] = if (one is Area) one.copy(parent = parent) else (one as Project).copy(place = parent)
        }
        // The areas of labels, only if something uses them.
        val tags = HashMap<String, String>()
        fun tagOf(label: String): String = tags.getOrPut(label) {
            (existing.firstOrNull { it.name.equals(label, ignoreCase = true) } ?: Tag(newId(), label).also { made += it }).id
        }
        fun areaOf(label: String): String {
            val name = areaName(label)
            val known = areas + made.filterIsInstance<Area>()
            return (known.firstOrNull { plain(it.name) == plain(name) }
                ?: Area(newId(), name, order = known.orderAfter { it.order }).also { made += it }).id
        }

        val children = data.tasks.groupBy { it.parentId }
        val ids = data.tasks.mapTo(HashSet()) { it.id }

        fun add(task: TodoistTask, place: String?, steps: List<TodoistTask>) {
            val action = actionOf(task, place, steps, today, newId)
            // A label that would be an area, but was not needed to give a place, stays as a tag.
            made += action.copy(tags = task.labels.filter { labels[it] == LabelAs.ATag || labels[it] == LabelAs.AnArea }.associate { tagOf(it) to true })
        }

        fun add(whole: TodoistTask, list: String?) {
            val label = whole.labels.firstOrNull { list == null && labels[it] == LabelAs.AnArea }
            val task = if (label == null) whole else whole.copy(labels = whole.labels - label)
            val below = descendants(task, children)
            val due = task.due?.day
            val cadence = cadenceOf(task)
            val isUnclear = task.due?.isRecurring == true && cadence == null
            // What only goes to the inbox has no place, so it needs no area.
            val place = if (label == null || isUnclear && below.isEmpty()) list else areaOf(label)
            if (isUnclear) {
                val text = listOf(task.content, task.due.string, task.description).filter { it.isNotBlank() }.joinToString("\n")
                made += Capture(newId(), text, today, Origin.IMPORTED, time = task.order.toLong())
                // Each one takes along what it has below.
                children[task.id].orEmpty().sortedBy { it.order }.forEach { add(it.copy(parentId = null), place) }
                return
            }
            // Subtasks with their own date need to be actions, and so the task becomes a project.
            if (below.any { it.due != null } && cadence == null) {
                val project = Project(newId(), task.content, today, place, note = task.description, order = task.order.toDouble())
                made += project
                if (due != null) add(task.copy(description = ""), project.id, emptyList())
                below.forEach { add(it, project.id, emptyList()) }
                return
            }
            add(task, place, below)
        }

        for (task in data.tasks.sortedBy { it.order }) {
            if (task.parentId != null && task.parentId in ids) continue
            if (projects[task.projectId] == ProjectAs.NOTHING) continue
            add(task, places[task.projectId])
        }
        // The person made these for something, even if no task has them now.
        for (label in data.labels) if (labels[label.name] == LabelAs.ATag) tagOf(label.name)
        return made
    }

    /** The one of [areas] that [project] goes to instead of making another with the same name. */
    fun areaLike(project: TodoistProject, areas: Collection<Area>): Area? =
        if (projects[project.id] == ProjectAs.AREA) areas.firstOrNull { plain(it.name.trim()) == plain(project.name.trim()) } else null

    private fun descendants(task: TodoistTask, children: Map<String?, List<TodoistTask>>): List<TodoistTask> =
        children[task.id].orEmpty().sortedBy { it.order }.flatMap { listOf(it) + descendants(it, children) }

    private fun actionOf(task: TodoistTask, place: String?, below: List<TodoistTask>, today: LocalDate, newId: () -> String): Action {
        val meanings = task.labels.mapNotNull { labels[it] }
        val due = task.due?.day
        val cadence = cadenceOf(task)
        val kind = routines[task.id] ?: RoutineAs.WAITS
        val routine = cadence?.let { routine(it, kind, due!!, LabelAs.WeekWindow in meanings) }
        return Action(
            id = newId(),
            name = task.content,
            created = today,
            importance = meanings.firstNotNullOfOrNull { (it as? LabelAs.Level)?.importance } ?: importance(task.priority),
            // What waits may already be late. What expires starts clean.
            routine = if (routine == null) emptyMap() else mapOf((if (kind == RoutineAs.WAITS) due!! else maxOf(due!!, today)) to routine),
            due = (task.deadline?.let { TodoistDue(it.date).day } ?: due).takeIf { routine == null },
            visibleFrom = due?.takeIf { routine == null && task.deadline != null },
            time = task.due?.time,
            minutes = task.duration?.let { if (it.unit == "day") null else it.amount }
                ?: meanings.firstNotNullOfOrNull { (it as? LabelAs.Minutes)?.minutes },
            place = place,
            note = task.description,
            steps = below.withIndex().associate { (i, step) -> newId() to Step(step.content, i + 1.0) },
            order = task.order.toDouble(),
        )
    }

    private fun cadenceOf(task: TodoistTask): Cadence? {
        val due = task.due?.takeIf { it.isRecurring } ?: return null
        return due.day?.let { readRepetition(due.string, it) }
    }

    private fun routine(cadence: Cadence, kind: RoutineAs, due: LocalDate, isWide: Boolean): Routine {
        // One fixed day with a window of a week is the same as once every week.
        val wide = if (isWide && cadence is Cadence.Weekdays && cadence.days.size == 1) Cadence.Every(1, Period.WEEK, due) else cadence
        val canBeWide = isWide && kind != RoutineAs.AVOID && when (wide) {
            is Cadence.Every -> wide.unit != Period.DAY || wide.n >= 7
            is Cadence.AfterLast -> wide.unit != Period.DAY || wide.n >= 7
            else -> false
        }
        return Routine(
            wide,
            if (canBeWide) Period.WEEK else Period.DAY,
            if (kind == RoutineAs.WAITS || cadence is Cadence.AfterLast) IfMissed.WAITS else IfMissed.EXPIRES,
            if (kind == RoutineAs.AVOID) Direction.AVOID else Direction.DO,
        )
    }

    private fun importance(priority: Int) = if (priority == 4) Importance.ESSENTIAL else Importance.IMPORTANT

    companion object {
        /** [areas] are the ones there already are. */
        fun guess(data: TodoistData, areas: Collection<Area> = emptyList()): ImportPlan {
            val parents = data.tasks.mapNotNullTo(HashSet()) { it.parentId }
            val byId = data.projects.associateBy { it.id }
            // The projects with some task, in them or further inside.
            val used = HashSet<String>()
            for (task in data.tasks) {
                var project = task.projectId
                while (project != null && used.add(project)) project = byId[project]?.parentId
            }
            val projects = data.projects.associate { p ->
                val tasks = data.tasks.filter { it.projectId == p.id }
                p.id to when {
                    p.isInbox -> ProjectAs.ONLY_TASKS
                    p.id !in used -> ProjectAs.NOTHING
                    // A list of routines is a list, not a part of life.
                    tasks.isNotEmpty() && tasks.all { it.due?.isRecurring == true } -> ProjectAs.ONLY_TASKS
                    else -> ProjectAs.AREA
                }
            }
            val names = areas.map { it.name } + data.projects.filter { projects[it.id] == ProjectAs.AREA }.map { it.name }
            return ImportPlan(
                data,
                projects,
                labels = (data.tasks.flatMap { it.labels } + data.labels.map { it.name }).distinct().sorted().associateWith { guessLabel(it, names) },
                routines = data.tasks.filter { it.due?.isRecurring == true && it.id !in parents }.associate { it.id to guessRoutine(it) },
            )
        }

        /** The [labels] that are not among [tags], and whether each one seems a plain tag, and not an importance, a time or an area. */
        fun missing(labels: List<TodoistLabel>, tags: Collection<Tag>, areas: Collection<Area>): Map<String, Boolean> =
            labels.map { it.name }.filter { name -> tags.none { it.name.equals(name, ignoreCase = true) } }.distinct().sorted()
                .associateWith { guessLabel(it, areas.map { area -> area.name }) == LabelAs.ATag }

        /** What an area made from [label] is called: «t_casa» gives «Casa». */
        fun areaName(label: String): String = label.replace(Regex("""^\p{L}{1,4}[_:]\s*(?=\p{L})"""), "").replace('_', ' ').trim()
            .replaceFirstChar { it.uppercase() }.ifEmpty { label }

        fun guessLabel(label: String, areas: Collection<String> = emptyList()): LabelAs {
            val text = plain(label)
            Regex("""(\d+)\s*(?:min|m)\b""").findAll(text).lastOrNull()?.let { return LabelAs.Minutes(it.groupValues[1].toInt().coerceIn(1, 1440)) }
            return when {
                "esencial" in text || "essential" in text -> LabelAs.Level(Importance.ESSENTIAL)
                "importante" in text || "important" in text -> LabelAs.Level(Importance.IMPORTANT)
                "mejora" in text || "improvement" in text -> LabelAs.Level(Importance.IMPROVEMENT)
                "rapida" in text || "quick" in text -> LabelAs.Minutes(5)
                "ventana" in text || "window" in text -> LabelAs.WeekWindow
                // How often it repeats is already in the repetition.
                Regex("diari|semanal|laborable|varias|mensual|daily|weekly|monthly").containsMatchIn(text) -> LabelAs.Nothing
                areas.any { plain(it) == plain(areaName(label)) } -> LabelAs.AnArea
                else -> LabelAs.ATag
            }
        }

        fun guessRoutine(task: TodoistTask): RoutineAs {
            val name = plain(task.content)
            if (name.startsWith("evitar ") || name.startsWith("no ") || name.startsWith("avoid ")) return RoutineAs.AVOID
            val due = task.due?.day ?: return RoutineAs.WAITS
            return when (val cadence = readRepetition(task.due.string, due)) {
                is Cadence.Weekdays -> if (cadence.days.size > 1) RoutineAs.HABIT else RoutineAs.WAITS
                is Cadence.Every -> if (cadence.n == 1 && cadence.unit == Period.DAY) RoutineAs.HABIT else RoutineAs.WAITS
                else -> RoutineAs.WAITS
            }
        }
    }
}
