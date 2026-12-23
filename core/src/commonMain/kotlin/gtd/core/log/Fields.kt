// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.log

import gtd.core.Entity
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Turns entities into fields and back. Each property is a field, and each element of a map is one
 * too, named `property/key`, so that two phones can change different elements.
 */
@OptIn(ExperimentalSerializationApi::class)
class Fields<T : Entity>(private val serializer: KSerializer<T>) {
    private val maps = with(serializer.descriptor) {
        (0 until elementsCount).filter { getElementDescriptor(it).kind == StructureKind.MAP }
            .mapTo(HashSet()) { getElementName(it) }
    }

    fun of(entity: T): Map<String, JsonElement> = flatten(json.encodeToJsonElement(serializer, entity) as JsonObject)

    /** What has to be written to go from [old] to [new]. A removed element becomes null. */
    fun difference(old: T?, new: T): Map<String, JsonElement> {
        val before = old?.let(::of).orEmpty()
        val after = of(new)
        // Something new only needs what differs from the defaults.
        val needed = if (old != null) null else flatten(brief.encodeToJsonElement(serializer, new) as JsonObject).keys
        val changed = after.filter { (field, value) -> before[field] != value && (needed == null || field in needed) }
        return changed + (before.keys - after.keys).associateWith { JsonNull }
    }

    /** Those without which there is nothing to show, such as the name. */
    private val required = with(serializer.descriptor) {
        (0 until elementsCount).filterNot(::isElementOptional).mapTo(HashSet()) { getElementName(it) }
    }

    /**
     * What a newer version wrote and this one does not understand is left out, one field at a time,
     * instead of hiding the whole entity. Throws if something required is missing.
     */
    fun entity(id: String, fields: Map<String, JsonElement>): T = try {
        decode(id, fields)
    } catch (_: IllegalArgumentException) {
        val base = fields.filterKeys { it in required }
        decode(id, fields.filter { (field, value) -> runCatching { decode(id, base + (field to value)) }.isSuccess })
    }

    private fun decode(id: String, fields: Map<String, JsonElement>): T {
        val properties = HashMap<String, JsonElement>()
        val elements = HashMap<String, HashMap<String, JsonElement>>()
        for ((field, value) in fields) {
            val slash = field.indexOf('/')
            if (slash < 0) {
                properties[field] = value
            } else if (value != JsonNull) {
                elements.getOrPut(field.substring(0, slash)) { HashMap() }[field.substring(slash + 1)] = value
            }
        }
        for ((property, values) in elements) properties[property] = JsonObject(values)
        properties["id"] = JsonPrimitive(id)
        return json.decodeFromJsonElement(serializer, JsonObject(properties))
    }

    private fun flatten(whole: JsonObject): Map<String, JsonElement> {
        val fields = LinkedHashMap<String, JsonElement>()
        for ((property, value) in whole) {
            when {
                property == "id" -> Unit
                property in maps -> (value as JsonObject).forEach { (key, v) -> fields["$property/$key"] = v }
                else -> fields[property] = value
            }
        }
        return fields
    }

    private companion object {
        // Unknown fields are ignored only here, to show the entity. The change that brought them
        // stays in the log as it came.
        // A value that only a newer version knows shows as the default one, and is not lost either.
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        val brief = Json { encodeDefaults = false }
    }
}
