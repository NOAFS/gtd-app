// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.LocalDate

/** The records that count, by action and in order. Cancelled ones are left out. Never changes. */
class RecordBook private constructor(
    private val byAction: Map<String, History>,
    private val cancelled: Set<String>,
) {
    /** What happened with one action. The same one goes on in later books until something changes in it. */
    private class History(val records: List<Record>) {
        val doneDays: Map<LocalDate?, Set<LocalDate>> by lazy(LazyThreadSafetyMode.PUBLICATION) { doneByOccasion(records) }
    }

    fun of(actionId: String): List<Record> = byAction[actionId]?.records.orEmpty()

    /** The days on which it was done, by the first day of the occasion they were for. */
    fun doneDays(actionId: String): Map<LocalDate?, Set<LocalDate>> = byAction[actionId]?.doneDays.orEmpty()

    val all: Sequence<Record> get() = byAction.values.asSequence().flatMap { it.records }

    /** The same records and [new] ones, in any order and possibly repeated. */
    operator fun plus(new: Collection<Record>): RecordBook {
        if (new.isEmpty()) return this
        val cancels = new.flatMap { it.cancels }
        val allCancelled = if (cancels.isEmpty()) cancelled else cancelled + cancels
        val next = HashMap(byAction)
        if (cancels.isNotEmpty()) {
            val gone = cancels.toHashSet()
            // An undo names the action it belongs to, so the rest need not be searched.
            for (id in new.filter { it.type == RecordType.UNDONE }.mapTo(HashSet()) { it.actionId }) {
                next[id]?.let { old -> next[id] = History(old.records.filter { it.id !in gone }) }
            }
        }
        val added = new.filter { it.type != RecordType.UNDONE && it.id !in allCancelled }
        for ((id, records) in added.groupBy { it.actionId }) {
            next[id] = History((next[id]?.records.orEmpty() + records).distinctBy { it.id }.sortedWith(ORDER))
        }
        return RecordBook(next, allCancelled)
    }

    companion object {
        private fun doneByOccasion(records: List<Record>): Map<LocalDate?, Set<LocalDate>> {
            val days = HashMap<LocalDate?, HashSet<LocalDate>>()
            for (it in records) if (it.type == RecordType.DONE) days.getOrPut(it.occasion) { HashSet() } += it.day
            return days
        }

        private val ORDER = compareBy<Record>({ it.sequence }, { it.id })
        val EMPTY = RecordBook(emptyMap(), emptySet())
        fun of(records: Collection<Record>) = EMPTY + records
    }
}
