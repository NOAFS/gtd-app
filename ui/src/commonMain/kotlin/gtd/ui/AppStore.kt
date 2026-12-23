// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Action
import gtd.core.Agenda
import gtd.core.Avoided
import gtd.core.DaySettings
import gtd.core.Done
import gtd.core.Pending
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Since
import gtd.core.Status
import gtd.core.effectiveDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** Something noted without deciding yet what it is. */
@Serializable
data class Capture(val id: String, val text: String)

@Serializable
data class AppData(
    val actions: List<Action> = emptyList(),
    val records: List<Record> = emptyList(),
    val captures: List<Capture> = emptyList(),
    val settings: DaySettings = DaySettings(),
    /** What was being written in capture, so that leaving never loses it. */
    val draft: String = "",
)

/** Where the data is kept. [write] must replace the previous content completely or not at all. */
interface Storage {
    fun read(): String?
    fun write(text: String)
}

/** What a captured note turns out to be. */
enum class Clarified { ACTION, SOMEDAY, ALREADY_DONE, DISCARDED }

/** Holds the data of the prototype and turns each touch into records. */
class AppStore(
    private val storage: Storage,
    private val now: () -> LocalDateTime,
    firstData: (LocalDate) -> AppData,
) {
    private val json = Json { ignoreUnknownKeys = true }

    var data by mutableStateOf(load(firstData))
        private set

    var today by mutableStateOf(effectiveDay(now()))
        private set

    /** The day on screen: today, or an earlier one to correct it. */
    var shownDay by mutableStateOf(today)
        private set

    val agenda: Agenda get() = Agenda(data.actions, data.records, data.settings)

    private fun load(firstData: (LocalDate) -> AppData): AppData {
        val saved = storage.read()
        if (saved != null) return json.decodeFromString(saved)
        return firstData(effectiveDay(now())).also { storage.write(json.encodeToString(it)) }
    }

    private fun change(new: AppData) {
        storage.write(json.encodeToString(new))
        data = new
    }

    /** Called when the app comes back and every minute, so that the day changes with it open. */
    fun refreshDay() {
        val day = effectiveDay(now())
        if (day == today) return
        if (shownDay == today) shownDay = day
        today = day
    }

    fun show(day: LocalDate) {
        if (day <= today) shownDay = day
    }

    fun complete(pending: Pending, variant: String? = pending.variant) =
        add(record(pending.action.id, RecordType.DONE, pending.occasion?.start, variant = variant))

    fun skip(pending: Pending) = add(record(pending.action.id, RecordType.SKIPPED, pending.occasion?.start))

    fun postpone(pending: Pending, to: LocalDate) =
        add(record(pending.action.id, RecordType.POSTPONED, pending.occasion?.start, postponedTo = to))

    fun happened(avoided: Avoided) = add(record(avoided.action.id, RecordType.HAPPENED, shownDay))

    fun complete(action: Action) = add(record(action.id, RecordType.DONE, null))

    fun undo(done: Done) = undo(done.action.id, done.records)

    fun undo(actionId: String, records: Set<String>) {
        add(record(actionId, RecordType.UNDONE, null, cancels = records))
    }

    fun chooseTaskOfTheDay(action: Action?) {
        val chosen = data.settings.taskOfTheDay
        val new = if (action == null) chosen - shownDay else chosen + (shownDay to action.id)
        change(data.copy(settings = data.settings.copy(taskOfTheDay = new)))
    }

    fun setMinimumDay(on: Boolean) {
        val days = data.settings.minimumDays
        change(data.copy(settings = data.settings.copy(minimumDays = if (on) days + shownDay else days - shownDay)))
    }

    fun keepDraft(text: String) {
        if (text != data.draft) change(data.copy(draft = text))
    }

    fun capture(text: String) {
        val clean = text.trim()
        change(
            data.copy(
                captures = if (clean.isEmpty()) data.captures else data.captures + Capture(newId(), clean),
                draft = "",
            ),
        )
    }

    /** Returns a function that puts everything back as it was. */
    fun clarify(capture: Capture, answer: Clarified): () -> Unit {
        val index = data.captures.indexOf(capture)
        val action = Action(
            id = newId(),
            name = capture.text,
            created = today,
            status = if (answer == Clarified.SOMEDAY) listOf(Since(today, Status.PAUSED)) else emptyList(),
        )
        val records = if (answer == Clarified.ALREADY_DONE) {
            listOf(record(action.id, RecordType.DONE, null, day = today))
        } else {
            emptyList()
        }
        change(
            data.copy(
                captures = data.captures - capture,
                actions = if (answer == Clarified.DISCARDED) data.actions else data.actions + action,
                records = data.records + records,
            ),
        )
        return {
            change(
                data.copy(
                    captures = data.captures.toMutableList().apply { add(index.coerceIn(0, size), capture) },
                    actions = data.actions.filter { it.id != action.id },
                    records = data.records.filter { it.actionId != action.id },
                ),
            )
        }
    }

    private fun add(record: Record): Record {
        change(data.copy(records = data.records + record))
        return record
    }

    private fun record(
        actionId: String,
        type: RecordType,
        occasion: LocalDate?,
        day: LocalDate = shownDay,
        variant: String? = null,
        postponedTo: LocalDate? = null,
        cancels: Set<String> = emptySet(),
    ) = Record(
        id = newId(),
        actionId = actionId,
        type = type,
        day = day,
        sequence = (data.records.maxOfOrNull { it.sequence } ?: 0) + 1,
        occasion = occasion,
        postponedTo = postponedTo,
        variant = variant,
        cancels = cancels,
    )

    private fun newId() = Random.nextLong().toULong().toString(36) + Random.nextLong().toULong().toString(36)
}
