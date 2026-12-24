// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Entity
import gtd.core.Record
import gtd.core.log.Kind
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val readable = Json { prettyPrint = true; encodeDefaults = false }

/** Everything in a file that people and other programs can read. */
fun exportText(data: Snapshot): String {
    fun <T : Entity> list(kind: Kind<T>) = JsonArray(data.all(kind).values.map { readable.encodeToJsonElement(kind.serializer, it) })
    val parts = LinkedHashMap<String, JsonElement>()
    parts["format"] = JsonPrimitive("urdimbre export 1")
    for (kind in Kinds.all) parts[kind.name] = list(kind)
    parts["record"] = JsonArray(
        data.records.all.sortedBy { it.sequence }.map { readable.encodeToJsonElement(Record.serializer(), it) }.toList(),
    )
    return readable.encodeToString(JsonObject.serializer(), JsonObject(parts))
}
