// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.assistant

import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Importance
import gtd.core.Lasting
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.RecordType
import gtd.core.Status
import gtd.core.at
import gtd.core.isInInbox
import gtd.core.log.Snapshot
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What was asked for cannot be done. The message is for whoever asked. */
class ToolException(message: String) : Exception(message)

/** What the person keeps from the assistant. */
data class Privacy(
    /** Ids of areas and projects. What is inside does not exist for the assistant. */
    val places: Set<String> = emptySet(),
    val inbox: Boolean = false,
)

/**
 * All that an assistant can do, whatever it uses to ask. The only thing it can write is a
 * [Proposal], which changes nothing until the person accepts it in the app.
 */
class Tools(private val db: Database, private val privacy: Privacy, private val today: LocalDate) {
    private val data: Snapshot = db.snapshot

    class Tool(
        val name: String,
        val title: String,
        val description: String,
        val isReadOnly: Boolean,
        val schema: JsonObject,
        internal val run: Tools.(Arguments, by: String) -> JsonObject,
    )

    // Reading

    /** Also when the private area was deleted, because that leaves loose what was in it. */
    private fun isPrivate(place: String?) = data.idsAbove(place).any { it in privacy.places }

    /** What was noted with a date is in the inbox too until the person accepts it. */
    private fun isPrivate(action: Action) = isPrivate(action.place) || privacy.inbox && data.isInInbox(action, today)

    private fun action(id: String): Action = data.actions[id]?.takeUnless(::isPrivate)
        ?: throw ToolException("There is no action with the id $id")

    private fun placeName(id: String?) = data.place(id)?.name

    private fun JsonObjectBuilder.about(action: Action) {
        put("id", action.id)
        put("name", action.name)
        placeName(action.place)?.let { put("place", it) }
        put("importance", action.importance.name.lowercase())
        action.due?.let { put("due", it.toString()) }
        action.time?.let { put("time", it.toString()) }
        if (action.otherTimes.isNotEmpty()) putJsonArray("other_reminders") { action.otherTimes.forEach { add(it.toString()) } }
        action.minutes?.let { put("minutes", it) }
        if (action.isRoutine) put("repeats", true)
        val status = data.actionsInPlace.first { it.id == action.id }.statusAt(today)
        if (status != Status.ACTIVE) put("status", status.name.lowercase())
        if (status == Status.WAITING && action.waitingFor.isNotEmpty()) put("waiting_for", action.waitingFor)
    }

    private fun JsonObjectBuilder.actions(key: String, actions: List<Action>, limit: Int = MAX_LIST) {
        val visible = actions.filterNot(::isPrivate)
        putJsonArray(key) { visible.take(limit).forEach { addJsonObject { about(it) } } }
        if (visible.size > limit) put("not_shown", visible.size - limit)
    }

    private fun today() = buildJsonObject {
        val agenda = data.agenda.today(today)
        put("day", today.toString())
        val pending = agenda.pending.filterNot { isPrivate(it.action) }
        putJsonArray("pending") {
            for (one in pending) addJsonObject {
                about(one.action)
                if (one.isTaskOfTheDay) put("task_of_the_day", true)
                if (one.late) put("late", true)
                if (one.lastChance) put("last_chance", true)
                one.variant?.let { put("variant", it) }
            }
        }
        // Not asked for, but it can be done all the same.
        if (agenda.paused.isNotEmpty()) actions("paused_by_rest", agenda.paused.map { it.action })
        actions("done", agenda.done.map { it.action })
        actions("avoid", agenda.avoid.map { it.action })
        put("minutes_left", pending.sumOf { it.action.minutes ?: 0 })
        data.settings.minutesPerDay[today.dayOfWeek.ordinal + 1]?.let { put("minutes_available", it) }
    }

    private fun list(a: Arguments) = buildJsonObject {
        val text = a.text("text", 200)
        val place = a.text("place", MAX_ID)
        val which = a.choice("status", listOf("next", "waiting", "someday", "routines", "all")) ?: "next"
        if (place != null) checkPlace(place)
        val base = when (which) {
            "next" -> data.agenda.today(today).pending.map { it.action } + data.agenda.next(today)
            else -> data.actionsInPlace.filter { it.isRoutine || Agenda.isOpen(it, data.records) }.filter {
                when (which) {
                    "waiting" -> it.statusAt(today) == Status.WAITING
                    "someday" -> it.statusAt(today) == Status.PAUSED
                    "routines" -> it.isRoutine && it.statusAt(today) == Status.ACTIVE
                    else -> it.statusAt(today) != Status.CLOSED
                }
            }
        }
        val found = base.distinctBy { it.id }.filter { action ->
            (text == null || action.name.contains(text, ignoreCase = true) || action.note.contains(text, ignoreCase = true)) &&
                (place == null || data.placesAbove(action.place).any { it.id == place })
        }
        actions("actions", found)
    }

    private fun detail(a: Arguments) = buildJsonObject {
        val action = action(a.required("id", MAX_ID))
        about(action)
        put("created", action.created.toString())
        if (action.note.isNotEmpty()) put("note", action.note)
        action.visibleFrom?.let { put("visible_from", it.toString()) }
        if (action.steps.isNotEmpty()) putJsonArray("steps") {
            for (step in action.steps.values.sortedBy { it.order }) addJsonObject {
                put("name", step.name)
                put("done", step.done)
            }
        }
        action.routine.at(today)?.let { put("routine", describe(it)) }
        val names = action.goals.keys.filter { data.settings.goals }.mapNotNull { data.goals[it] }.filterNot { isPrivate(it.place) }.map { it.name }
        if (names.isNotEmpty()) put("goals", JsonArray(names.map(::JsonPrimitive)))
        val done = data.records.of(action.id).filter { it.type == RecordType.DONE }.map { it.day }
        put("times_done", done.size)
        done.maxOrNull()?.let { put("last_done", it.toString()) }
    }

    private fun places() = buildJsonObject {
        fun visible(one: Lasting) = one.statusAt(today) != Status.CLOSED
        putJsonArray("areas") {
            for (area in data.areas.values.filter { visible(it) && !isPrivate(it.id) }.sortedBy { it.order }) addJsonObject {
                put("id", area.id)
                put("name", area.name)
                if (area.direction.isNotEmpty()) put("direction", area.direction)
                placeName(area.parent)?.let { put("inside", it) }
            }
        }
        putJsonArray("projects") {
            for (project in data.projects.values.filter { visible(it) && !isPrivate(it.id) }.sortedBy { it.order }) addJsonObject {
                put("id", project.id)
                put("name", project.name)
                placeName(project.place)?.let { put("area", it) }
                project.statusAt(today).let { if (it != Status.ACTIVE) put("status", it.name.lowercase()) }
                if (project.note.isNotEmpty()) put("where_things_stand", project.note)
                put("open_actions", data.actions.values.count { it.place == project.id && !it.isRoutine && Agenda.isOpen(it, data.records) })
            }
        }
        // Who has turned them off does not want to hear about them.
        if (data.settings.goals) putJsonArray("goals") {
            for (goal in data.goals.values.filter { visible(it) && !isPrivate(it.place) }.sortedBy { it.order }) addJsonObject {
                put("id", goal.id)
                put("name", goal.name)
                placeName(goal.place)?.let { put("area", it) }
                goal.current?.value?.let { milestone ->
                    putJsonObject("milestone") {
                        put("what", milestone.text)
                        if (milestone.measure.isNotEmpty()) put("measure", milestone.measure)
                        milestone.checkOn?.let { put("check_on", it.toString()) }
                    }
                }
            }
        }
    }

    private fun history(a: Arguments) = buildJsonObject {
        val days = a.number("days", 1..366) ?: 7
        val from = today.minus(days - 1, DateTimeUnit.DAY)
        put("from", from.toString())
        put("to", today.toString())
        val visible = data.actionsInPlace.filterNot(::isPrivate)
        putJsonArray("done") {
            visible.filterNot { it.isRoutine }.flatMap { action ->
                data.records.of(action.id).filter { it.type == RecordType.DONE && it.day in from..today }.map { it.day to action }
            }.sortedBy { it.first }.takeLast(MAX_LIST).forEach { (day, action) ->
                addJsonObject {
                    put("day", day.toString())
                    put("name", action.name)
                }
            }
        }
        putJsonArray("routines") {
            for (action in visible.filter { it.isRoutine && it.statusAt(today) == Status.ACTIVE }.take(MAX_LIST)) {
                val c = data.agenda.consistency(action, maxOf(from, action.created), today, today)
                if (c.fulfilled + c.missed > 0) addJsonObject {
                    put("id", action.id)
                    put("name", action.name)
                    put("fulfilled", c.fulfilled)
                    put("missed", c.missed)
                }
            }
        }
    }

    private fun inbox() = buildJsonObject {
        if (privacy.inbox) throw ToolException("The person keeps the inbox private")
        val captures = data.captures.values.sortedBy { it.time }
        putJsonArray("captures") {
            for (capture in captures.take(MAX_LIST)) addJsonObject {
                put("text", capture.text.take(MAX_NOTE))
                put("created", capture.created.toString())
            }
        }
        if (captures.size > MAX_LIST) put("not_shown", captures.size - MAX_LIST)
    }

    private fun proposals() = buildJsonObject {
        putJsonArray("proposals") { data.proposals.values.sortedBy { it.time }.filter(::isVisible).forEach { addJsonObject { about(it) } } }
    }

    private fun isVisible(proposal: Proposal) =
        !isPrivate(proposal.place) && data.actions[proposal.action]?.let(::isPrivate) != true

    private fun JsonObjectBuilder.about(proposal: Proposal) {
        put("proposal_id", proposal.id)
        put("kind", proposal.kind.name.lowercase())
        (proposal.name ?: data.actions[proposal.action]?.name)?.let { put("name", it) }
        put("waiting_since", proposal.created.toString())
    }

    // Suggesting

    private fun checkPlace(id: String) {
        if (data.place(id) == null || isPrivate(id)) throw ToolException("There is no area or project with the id $id")
    }

    /** What is new and goes in something closed is never seen, and the person would not know why. To move there what exists, the app warns first. */
    private fun checkOpenPlace(id: String) {
        checkPlace(id)
        if (data.placesAbove(id).any { it.statusAt(today) == Status.CLOSED }) throw ToolException("The area or project with the id $id is closed")
    }

    private fun propose(kind: ProposalKind, a: Arguments, by: String): JsonObject {
        if (data.proposals.size >= MAX_PROPOSALS) {
            throw ToolException("$MAX_PROPOSALS proposals are already waiting. The person has to look at them first.")
        }
        val isNew = kind == ProposalKind.NEW_ACTION || kind == ProposalKind.NEW_PROJECT
        val about = if (isNew) null else action(a.required("id", MAX_ID))
        val proposal = Proposal(
            id = Database.newId(),
            created = today,
            kind = kind,
            by = clean(by, 40).replace('\n', ' '),
            reason = a.text("reason", 500).orEmpty(),
            action = about?.id,
            name = (if (isNew) a.required("name", MAX_NAME) else a.text("name", MAX_NAME))?.replace('\n', ' '),
            note = a.text("note", MAX_NOTE),
            due = a.date("due"),
            visibleFrom = a.date("visible_from"),
            minutes = a.number("minutes", 1..1440),
            importance = a.choice("importance", Importance.entries.map { it.name.lowercase() })?.let { Importance.valueOf(it.uppercase()) },
            place = a.text("place", MAX_ID)?.also { if (kind == ProposalKind.CHANGE) checkPlace(it) else checkOpenPlace(it) },
            steps = a.texts("steps", 30, MAX_NAME),
            time = db.now(),
        )
        if (proposal.place != null && kind == ProposalKind.NEW_PROJECT && data.areas[proposal.place] == null) {
            throw ToolException("A project goes in an area, not in another project")
        }
        if (kind == ProposalKind.CHANGE && proposal == Proposal(proposal.id, today, kind, proposal.by, proposal.reason, proposal.action, time = proposal.time)) {
            throw ToolException("It does not say what to change")
        }
        db.write { put(proposal) }
        return buildJsonObject {
            put("proposal_id", proposal.id)
            put("state", "Waiting for the person to accept it in the app. Nothing has changed yet.")
        }
    }

    private fun withdraw(a: Arguments): JsonObject {
        val id = a.required("proposal_id", MAX_ID)
        val proposal = data.proposals[id]?.takeIf(::isVisible) ?: throw ToolException("No proposal is waiting with the id $id")
        db.write { delete(proposal) }
        return buildJsonObject { put("state", "Withdrawn") }
    }

    fun call(name: String, arguments: JsonObject, by: String): JsonObject {
        val tool = all.firstOrNull { it.name == name } ?: throw ToolException("There is no tool called ${clean(name, 60)}")
        val known = (tool.schema["properties"] as JsonObject).keys
        arguments.keys.firstOrNull { it !in known }?.let { throw ToolException("$name has no argument called ${clean(it, 60)}") }
        return visible(tool.run(this, Arguments(arguments), by)) as JsonObject
    }

    companion object {
        private const val MAX_LIST = 200
        private const val MAX_ID = 100
        private const val MAX_NAME = 300
        private const val MAX_NOTE = 5_000
        const val MAX_PROPOSALS = 50

        private fun text(description: String) = buildJsonObject { put("type", "string"); put("description", description) }
        private fun number(description: String) = buildJsonObject { put("type", "integer"); put("description", description) }
        private fun date(description: String) = buildJsonObject { put("type", "string"); put("format", "date"); put("description", "$description, as YYYY-MM-DD") }
        private fun choice(description: String, vararg values: String) = buildJsonObject {
            put("type", "string"); put("description", description); put("enum", JsonArray(values.map(::JsonPrimitive)))
        }
        private fun texts(description: String) = buildJsonObject {
            put("type", "array"); putJsonObject("items") { put("type", "string") }; put("description", description)
        }

        private fun schema(vararg properties: Pair<String, JsonObject>, required: List<String> = emptyList()) = buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(properties.toMap()))
            if (required.isNotEmpty()) put("required", JsonArray(required.map(::JsonPrimitive)))
            put("additionalProperties", false)
        }

        private val REASON = "reason" to text("Why, in one sentence for the person")
        private val DETAILS = arrayOf(
            "note" to text("Details. In a change, it replaces the note there is"),
            "due" to date("Day by which it has to be done. Only if there is a real deadline"),
            "visible_from" to date("Hide it until this day"),
            "minutes" to number("Estimated minutes"),
            "importance" to choice("How much it matters", "essential", "important", "improvement"),
            "place" to text("Id of the area or project it goes in, from list_places"),
        )
        private val ID = "id" to text("Id of the action")

        val all: List<Tool> = listOf(
            Tool("get_today", "Today", "What is pending, done and to be avoided today.", true, schema()) { _, _ -> today() },
            Tool(
                "list_actions", "Actions", "Finds actions. Without arguments, those that can be done now.", true,
                schema(
                    "status" to choice("Which ones", "next", "waiting", "someday", "routines", "all"),
                    "place" to text("Only inside this area or project, by its id"),
                    "text" to text("Only those with this in their name or note"),
                ),
            ) { a, _ -> list(a) },
            Tool("get_action", "One action", "All the details of one action.", true, schema(ID, required = listOf("id"))) { a, _ -> detail(a) },
            Tool("list_places", "Areas, projects and goals", "How the person's life is organised.", true, schema()) { _, _ -> places() },
            Tool(
                "get_history", "What has been done", "What was done in the last days, and how the routines went.", true,
                schema("days" to number("How many days back, 7 if it is not said")),
            ) { a, _ -> history(a) },
            Tool("list_inbox", "Inbox", "What the person has noted without deciding yet what it is.", true, schema()) { _, _ -> inbox() },
            Tool("list_proposals", "Waiting proposals", "Proposals that the person has not answered yet.", true, schema()) { _, _ -> proposals() },
            Tool(
                "propose_action", "Suggest an action", "Suggests a new action. The person decides in the app.", false,
                schema(
                    "name" to text("What to do, beginning with a verb"), *DETAILS,
                    "steps" to texts("Steps to tick inside the action"), REASON, required = listOf("name"),
                ),
            ) { a, by -> propose(ProposalKind.NEW_ACTION, a, by) },
            Tool(
                "propose_project", "Suggest a project", "Suggests a project with its first actions. The person decides in the app.", false,
                schema(
                    "name" to text("The result it seeks"), "note" to text("Where things stand"), "place" to text("Id of the area it goes in"),
                    "steps" to texts("Its actions, in order"), REASON, required = listOf("name"),
                ),
            ) { a, by -> propose(ProposalKind.NEW_PROJECT, a, by) },
            Tool(
                "propose_change", "Suggest a change", "Suggests changing an action. Only what is said would change. The person decides in the app.", false,
                schema(ID, "name" to text("New name"), *DETAILS, "steps" to texts("Steps to add"), REASON, required = listOf("id")),
            ) { a, by -> propose(ProposalKind.CHANGE, a, by) },
            Tool(
                "propose_done", "Suggest that it is done", "Suggests marking an action as done. The person decides in the app.", false,
                schema(ID, REASON, required = listOf("id")),
            ) { a, by -> propose(ProposalKind.DONE, a, by) },
            Tool(
                "propose_someday", "Suggest leaving it for someday", "Suggests setting an action aside for someday. The person decides in the app.", false,
                schema(ID, REASON, required = listOf("id")),
            ) { a, by -> propose(ProposalKind.SOMEDAY, a, by) },
            Tool(
                "propose_delete", "Suggest deleting", "Suggests deleting an action. The person decides in the app, after a warning.", false,
                schema(ID, REASON, required = listOf("id")),
            ) { a, by -> propose(ProposalKind.DELETE, a, by) },
            Tool(
                "withdraw_proposal", "Withdraw a proposal", "Takes back a proposal that is still waiting.", false,
                schema("proposal_id" to text("Its id"), required = listOf("proposal_id")),
            ) { a, _ -> withdraw(a) },
        )

        private fun describe(routine: gtd.core.Routine) = buildJsonObject {
            put("cadence", when (val c = routine.cadence) {
                is gtd.core.Cadence.Weekdays -> c.days.sorted().joinToString(", ") { it.name.lowercase() }
                is gtd.core.Cadence.Every -> "every ${c.n} ${c.unit.name.lowercase()}, from ${c.anchor}"
                is gtd.core.Cadence.AfterLast ->
                    if (c.isSpaced) "to review what was learned: ${(c.before + c.n).joinToString(", ")} days after each time, and then always ${c.n}"
                    else "${c.n} ${c.unit.name.lowercase()} after the last time"
                is gtd.core.Cadence.Quota -> "${c.times} times per ${c.per.name.lowercase()}"
            })
            put("if_missed", routine.ifMissed.name.lowercase())
            if (routine.direction == gtd.core.Direction.AVOID) put("to_avoid", true)
        }
    }
}

private val OTHER_LINES = Regex("[\u2028\u2029]")

/**
 * Text that nobody sees on the screen, but that an assistant would read. The joiners of some
 * scripts and of emoji stay, but not many in a row, which could be a message.
 */
private val INVISIBLE = Regex(
    "[\\u00ad\\u034f\\u115f\\u1160\\u17b4\\u17b5\\u180b-\\u180f\\u200b\\u2060-\\u2065\\u206a-\\u206f\\u3164\\ufe00-\\ufe0d\\ufeff\\uffa0\\ufff0-\\ufffb" +
        "\\x{e0000}-\\x{e0fff}]|[\\u200c\\u200d\\ufe0e\\ufe0f]{3,}",
)

/** Without the characters that could make a text look like something else on the screen. */
internal fun clean(text: String, limit: Int): String = text.replace("\r\n", "\n").replace(OTHER_LINES, "\n").replace(INVISIBLE, "").filterNot { c ->
    c.isISOControl() && c != '\n' || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069' || c in '\u200e'..'\u200f' || c == '\u061c'
}.trim().take(limit).trimEnd { it.isHighSurrogate() }

/** Only what the person can see too: a task that came from somebody else could bring hidden orders. */
private fun visible(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(element.mapValues { visible(it.value) })
    is JsonArray -> JsonArray(element.map(::visible))
    is JsonPrimitive -> if (element.isString) JsonPrimitive(clean(element.content, Int.MAX_VALUE)) else element
}

/** Without its message, which can quote what was being read, such as the token. */
internal fun traceOf(e: Exception) = "${e.javaClass.name}${e.stackTrace.firstOrNull()?.let { " at $it" }.orEmpty()}"

/** What comes from outside, checked piece by piece. */
class Arguments(private val values: JsonObject) {
    private fun primitive(name: String): JsonPrimitive? = when (val value: JsonElement? = values[name]) {
        null, JsonNull -> null
        is JsonPrimitive -> value
        else -> throw ToolException("$name has to be a single value")
    }

    /** Null if it is missing or empty. */
    fun text(name: String, limit: Int): String? {
        val text = clean(primitive(name)?.contentOrNull ?: return null, Int.MAX_VALUE)
        if (text.length > limit) throw ToolException("$name is too long: $limit characters at most")
        return text.ifEmpty { null }
    }

    fun required(name: String, limit: Int): String = text(name, limit) ?: throw ToolException("$name is missing")

    fun texts(name: String, count: Int, limit: Int): List<String> {
        val list = when (val value = values[name]) {
            null, JsonNull -> return emptyList()
            is JsonArray -> value
            else -> throw ToolException("$name has to be a list")
        }
        if (list.size > count) throw ToolException("$name has too many elements: $count at most")
        return list.mapNotNull { Arguments(JsonObject(mapOf(name to it))).text(name, limit)?.replace('\n', ' ') }
    }

    fun number(name: String, range: IntRange): Int? {
        val value = primitive(name) ?: return null
        return value.intOrNull?.takeIf { it in range } ?: throw ToolException("$name has to be a number from ${range.first} to ${range.last}")
    }

    fun date(name: String): LocalDate? {
        val value = text(name, 10) ?: return null
        val day = runCatching { LocalDate.parse(value) }.getOrNull()?.takeIf { it.year in 2000..2200 }
        return day ?: throw ToolException("$name has to be a date such as 2027-01-31")
    }

    fun choice(name: String, among: List<String>): String? {
        val value = text(name, 50) ?: return null
        return value.takeIf { it in among } ?: throw ToolException("$name has to be one of: ${among.joinToString()}")
    }
}
