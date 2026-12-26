// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.log

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The fields of one entity after joining changes from any device. Whatever the order in which the
 * same changes arrive, it ends up the same.
 */
class EntityState {
    private class Cell {
        /** Values that no other known one replaces. More than one means nobody has seen them all. */
        val heads = HashMap<Stamp, JsonElement>()

        /** Replaced before arriving here. */
        val early = HashSet<Stamp>()
    }

    private val cells = HashMap<String, Cell>()
    private val touched = HashMap<String, Long>()
    private val deletes = ArrayList<Pair<Map<String, Long>, Long>>()
    private val erases = ArrayList<Map<String, Long>>()

    fun apply(change: Change) {
        when (val body = change.body) {
            is Body.Set -> {
                touched[change.device] = maxOf(touched[change.device] ?: 0, change.seq)
                val cell = cells.getOrPut(body.field) { Cell() }
                for (stamp in body.replaces) if (cell.heads.remove(stamp) == null) cell.early += stamp
                if (!cell.early.remove(change.stamp)) cell.heads[change.stamp] = body.value
            }
            is Body.Delete -> deletes += body.seen to change.time
            is Body.Erase -> {
                deletes += body.seen to change.time
                erases += body.seen
            }
            is Body.Add -> error("Records do not belong to an entity state")
        }
    }

    /** Deleted unless something changed that whoever deleted it had not seen. */
    val isDeleted: Boolean
        get() = touched.isEmpty() || deletedAt != null

    /** When it was deleted, or null if it was not. */
    val deletedAt: Long?
        get() = deletes.filter { (seen, _) -> isAllIn(seen) }.minOfOrNull { it.second }

    /** Deleted for good: nothing of it has to stay. */
    val isErased: Boolean get() = erases.any(::isAllIn)

    private fun isAllIn(seen: Map<String, Long>) = touched.all { (device, seq) -> seq <= (seen[device] ?: 0) }

    fun heads(field: String): List<Stamp> = cells[field]?.heads?.keys?.sorted().orEmpty()

    fun fields(): Map<String, JsonElement> = cells.entries
        .filter { it.value.heads.isNotEmpty() }
        .associate { (field, cell) -> field to if (field in TEXTS) bothTexts(cell) else last(cell) }

    /** What the next delete has to say it has seen. */
    fun seen(): Map<String, Long> = touched.toMap()

    private fun last(cell: Cell) = cell.heads.maxBy { it.key }.value

    private fun bothTexts(cell: Cell): JsonElement {
        if (cell.heads.size == 1) return cell.heads.values.single()
        val texts = cell.heads.toList().sortedBy { it.first }
            .mapNotNull { (it.second as? JsonPrimitive)?.contentOrNull?.trim() }
        return JsonPrimitive(texts.filter { it.isNotEmpty() }.distinct().joinToString("\n\n"))
    }

    private companion object {
        /** Long texts, where losing what the other phone wrote would hurt. */
        val TEXTS = setOf("note")
    }
}
