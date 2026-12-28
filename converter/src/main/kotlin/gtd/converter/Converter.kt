// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.converter

import gtd.core.Action
import gtd.core.Measure
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.log.Body
import gtd.core.log.EntityState
import gtd.core.log.Kinds
import gtd.data.Database
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** The same one in every action and every time, so that doing it twice, or on two computers, changes nothing more. */
internal const val KEY = "amount"

/** What would be left to change. */
class Conversion internal constructor(internal val actions: List<Pair<Action, Measure>>, internal val records: List<Record>) {
    val isEmpty get() = actions.isEmpty() && records.isEmpty()
    val names: List<String> get() = actions.map { (action, m) -> action.name + (m.usual?.let { ": ${it.toBigDecimal().stripTrailingZeros().toPlainString()} ${m.unit}".trimEnd() } ?: "") }
    val marks: Int get() = records.size
}

/**
 * Looks for the amounts of the versions until 0.3.24. [name] is what they will be called. What is in the
 * trash is left alone, because changing it would bring it back.
 */
fun conversionOf(db: Database, name: String): Conversion {
    val now = db.snapshot
    val old = amounts(db)
    val records = now.records.all.filter { it.type == RecordType.DONE && it.quantity != null && it.actionId in now.actions }.toList()
    val used = records.mapTo(HashSet()) { it.actionId }
    val actions = now.actions.values.sortedBy { it.name }.mapNotNull { action ->
        val (usual, unit) = old[action.id] ?: (null to "")
        if (KEY in action.measures || usual == null && action.id !in used) return@mapNotNull null
        val first = (action.measures.values.minOfOrNull { it.order } ?: 1.0) - 1
        // One that no longer had an amount keeps what was noted, and asks for nothing.
        action to Measure(name, order = first, retired = usual == null, isNumber = true, unit = unit, usual = usual, addsUp = true)
    }
    return Conversion(actions, records)
}

/** Only adds changes, as a phone would, so the others receive them like any other. */
fun convert(db: Database, conversion: Conversion) = db.write {
    for ((action, measure) in conversion.actions) put(action.copy(measures = action.measures + (KEY to measure)), from = action)
    for (record in conversion.records) {
        val new = record.copy(id = "${record.id}-$KEY", quantity = null, measures = record.measures + (KEY to record.quantity!!))
        add(Record("${record.id}-undone", record.actionId, RecordType.UNDONE, record.day, 0, cancels = setOf(record.id)))
        add(new)
        // The routine done with the task of the day is found by its record.
        for (day in before.days.values) if (day.mark == record.id) put(day.copy(mark = new.id), from = day)
    }
}

/** The amount and the unit that each action had. This version of [Action] no longer knows them, but the changes still say them. */
private fun amounts(db: Database): Map<String, Pair<Double?, String>> {
    val states = HashMap<String, EntityState>()
    for ((device, head) in db.heads()) {
        var after = 0L
        while (after < head) {
            val some = db.changes(device, after, 1000)
            for (change in some) (change.body as? Body.Set)?.takeIf { it.kind == Kinds.ACTION.name }?.let { states.getOrPut(it.id) { EntityState() }.apply(change) }
            after = some.lastOrNull()?.seq ?: break
        }
    }
    return states.mapValues { (_, state) ->
        val fields = state.fields()
        (fields["quantity"] as? JsonPrimitive)?.doubleOrNull to (fields["unit"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}
