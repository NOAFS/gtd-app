// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.todoist

import gtd.core.effectiveDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/** What is read from Todoist. Nothing is ever changed there. */
@Serializable
data class TodoistData(
    val projects: List<TodoistProject> = emptyList(),
    val tasks: List<TodoistTask> = emptyList(),
    /** Those that the person has, also if no task uses them. */
    val labels: List<TodoistLabel> = emptyList(),
)

@Serializable
data class TodoistLabel(val name: String)

@Serializable
data class TodoistProject(
    val id: String,
    val name: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("child_order") val order: Int = 0,
    @SerialName("inbox_project") val isInbox: Boolean = false,
)

@Serializable
data class TodoistTask(
    val id: String,
    val content: String,
    val description: String = "",
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    val labels: List<String> = emptyList(),
    /** From 1, normal, to 4, the most urgent. */
    val priority: Int = 1,
    val due: TodoistDue? = null,
    val deadline: TodoistDeadline? = null,
    val duration: TodoistDuration? = null,
    @SerialName("child_order") val order: Int = 0,
)

@Serializable
data class TodoistDue(
    /** A date, or a date and a time. */
    val date: String,
    /** As it was written, such as «every 3 days». */
    val string: String = "",
    @SerialName("is_recurring") val isRecurring: Boolean = false,
) {
    val day: LocalDate? get() = dayIn(TimeZone.currentSystemDefault())
    val time: LocalTime? get() = momentIn(TimeZone.currentSystemDefault())?.time?.let { LocalTime(it.hour, it.minute) }

    /**
     * With a fixed time zone the date comes in UTC, where late in the evening it may be another day.
     * And something at two in the morning belongs, in the app, to the day before.
     */
    internal fun dayIn(zone: TimeZone): LocalDate? =
        momentIn(zone)?.let(::effectiveDay) ?: runCatching { LocalDate.parse(date.take(10)) }.getOrNull()

    private fun momentIn(zone: TimeZone): LocalDateTime? = runCatching {
        if (date.endsWith("Z")) Instant.parse(date).toLocalDateTime(zone) else LocalDateTime.parse(date)
    }.getOrNull()
}

@Serializable
data class TodoistDeadline(val date: String)

@Serializable
data class TodoistDuration(val amount: Int, val unit: String = "minute")

@Serializable
private data class Page<T>(val results: List<T> = emptyList(), @SerialName("next_cursor") val next: String? = null)

private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

fun readTodoist(text: String): TodoistData = json.decodeFromString(text)

/** Reads everything through Todoist's API. [get] receives an address and returns what it answers. */
suspend fun fetchTodoist(get: suspend (url: String) -> String) = TodoistData(
    fetchAll("projects", get) { json.decodeFromString<Page<TodoistProject>>(it) },
    fetchAll("tasks", get) { json.decodeFromString<Page<TodoistTask>>(it) },
    fetchLabels(get),
)

/** Reads only the labels, as [fetchTodoist] does. */
suspend fun fetchLabels(get: suspend (url: String) -> String): List<TodoistLabel> =
    fetchAll("labels", get) { json.decodeFromString<Page<TodoistLabel>>(it) }

private suspend fun <T> fetchAll(what: String, get: suspend (url: String) -> String, read: (String) -> Page<T>): List<T> {
    val found = ArrayList<T>()
    var cursor: String? = null
    // A limit, in case the answer always says that there is more.
    repeat(500) {
        val page = read(get("https://api.todoist.com/api/v1/$what?limit=200" + cursor?.let { "&cursor=$it" }.orEmpty()))
        found += page.results
        cursor = page.next ?: return found
    }
    return found
}
