// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.log

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * When something was changed. [time] is a hybrid logical clock: it follows the phone's clock but
 * is always later than everything that phone had seen, so a clock set wrong cannot undo a newer
 * change. [device] breaks ties, so every phone sorts changes in the same way.
 */
@Serializable
data class Stamp(val time: Long, val device: String) : Comparable<Stamp> {
    override fun compareTo(other: Stamp) = compareValuesBy(this, other, { it.time }, { it.device })
}

/**
 * The only thing that is stored and synchronised. A change never changes: everything on screen is
 * computed from the set of changes, and the result does not depend on the order they arrive in.
 *
 * [device] and [seq] identify it. Each device numbers its own from 1, without gaps.
 */
@Serializable
data class Change(val device: String, val seq: Long, val time: Long, val body: Body) {
    val stamp get() = Stamp(time, device)

    /**
     * The same without what a person wrote in it. It keeps its number and its place among the others,
     * so that synchronisation still finds no gaps, and that something was done on a day.
     */
    fun erased(): Change = when (body) {
        is Body.Set -> if (body.saysWhere) this else copy(body = body.copy(value = JsonNull))
        is Body.Add -> copy(body = Body.Add(body.record.copy(variant = null, quantity = null, measures = emptyMap(), note = "")))
        else -> this
    }

    /** Whether they are the same change, although one of the two may have been erased already. */
    fun isSameAs(other: Change?) = other != null && (this == other || erased() == other || this == other.erased())
}

@Serializable
sealed interface Body {
    /**
     * Gives [field] of an entity a new [value]. [replaces] names the values it was looking at. Two
     * changes that do not name each other were made without knowing about each other.
     */
    @Serializable
    @kotlinx.serialization.SerialName("set")
    data class Set(
        val kind: String,
        val id: String,
        val field: String,
        val value: JsonElement,
        val replaces: List<Stamp> = emptyList(),
    ) : Body {
        /** Where a place was. It is only an id, and what was inside goes on being as private as what is above. */
        internal val saysWhere get() = kind == Kinds.AREA.name && field == "parent" || kind == Kinds.PROJECT.name && field == "place"
    }

    /** Deletes an entity as it was with the changes in [seen]. Any other change to it wins. */
    @Serializable
    @kotlinx.serialization.SerialName("delete")
    data class Delete(val kind: String, val id: String, val seen: Map<String, Long>) : Body

    /**
     * Like [Delete], and besides every device takes out what the changes in [seen] said, for good. Without
     * it, each one does the same by itself some time after something is deleted. See docs/sync.md.
     */
    @Serializable
    @kotlinx.serialization.SerialName("erase")
    data class Erase(val kind: String, val id: String, val seen: Map<String, Long>) : Body

    /** Something that happened. See [gtd.core.Record]. */
    @Serializable
    @kotlinx.serialization.SerialName("record")
    data class Add(val record: gtd.core.Record) : Body
}

/** How far each device has been read: its last [Change.seq], with nothing missing before it. */
typealias Heads = Map<String, Long>

/**
 * What synchronisation needs from the database. It can treat [Change.body] as opaque.
 * All calls block and are safe from any thread, but not from the main one.
 */
interface ChangeLog {
    /** The id of this installation. A reinstalled app is a new device. */
    val device: String

    fun heads(): Heads

    /** Grows each time that something is taken out of the changes there already were. */
    val erasures: Long get() = 0

    /** Changes of [device] after [afterSeq], in order. */
    fun changes(device: String, afterSeq: Long, limit: Int): List<Change>

    /**
     * Stores changes from other devices, all or none. Repeated ones are ignored. For each device
     * they must follow on from [heads]; otherwise it throws and stores nothing.
     */
    fun receive(changes: List<Change>)

    /**
     * For a phone restored from an old copy, or cloned, which would number again changes that
     * others have already read. Takes a new [device]: the first [keep] changes stay with the old
     * one, and the later ones move to the new one, numbered from 1.
     */
    fun renewDevice(keep: Long)
}
