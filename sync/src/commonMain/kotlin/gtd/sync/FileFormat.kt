// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.log.Change
import gtd.core.log.Heads
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val FORMAT = 1

/**
 * First line of every data file; each of the others is a change. It repeats the name and the
 * epoch, which are visible to the server, so that swapping or renaming files is noticed.
 */
@Serializable
internal data class Header(
    val format: Int,
    val epoch: String,
    val name: String,
    /** What the device that wrote it had read. In a full copy, exactly what it contains. */
    val heads: Heads,
)

/** Only to read the version of a header from the future. */
@Serializable
private data class Version(val format: Int)

/** A change, or null if it was written by a newer version of the app and cannot be understood. */
internal data class Line(val device: String, val seq: Long, val change: Change?)

@Serializable
private data class Identity(val device: String, val seq: Long)

/** Strict: ignoring something unknown and passing it on later would lose it. */
private val strict = Json
private val lenient = Json { ignoreUnknownKeys = true }

internal class FileFormat(private val crypto: Crypto) {
    fun write(key: String, epoch: String, name: String, heads: Heads, changes: Sequence<Change>): ByteArray =
        crypto.seal(key, lines(epoch, name, heads, changes))

    /** The header and its changes, read as they are asked for. Throws [DamagedFileException]. */
    fun read(key: String, epoch: String, name: String, bytes: ByteArray): Pair<Header, Sequence<Line>> =
        parse(crypto.open(key, bytes), epoch, name)

    fun lines(epoch: String, name: String, heads: Heads, changes: Sequence<Change>): Sequence<String> =
        sequenceOf(strict.encodeToString(Header(FORMAT, epoch, name, heads))) +
            changes.map { strict.encodeToString(it) }

    fun parse(lines: Sequence<String>, epoch: String, name: String): Pair<Header, Sequence<Line>> {
        val all = lines.iterator()
        val first = if (all.hasNext()) all.next() else throw DamagedFileException("Empty file")
        val header = try {
            if (lenient.decodeFromString<Version>(first).format > FORMAT) throw SyncException(Problem.UpdateNeeded)
            lenient.decodeFromString<Header>(first)
        } catch (e: SerializationException) {
            throw DamagedFileException("Unreadable header", e)
        }
        if (header.epoch != epoch || header.name != name) throw DamagedFileException("The file is not in its place")
        return header to all.asSequence().map(::line)
    }

    private fun line(text: String): Line = try {
        val change = strict.decodeFromString<Change>(text)
        Line(change.device, change.seq, change)
    } catch (_: IllegalArgumentException) {
        val identity = try {
            lenient.decodeFromString<Identity>(text)
        } catch (e: SerializationException) {
            throw DamagedFileException("Unreadable change", e)
        }
        Line(identity.device, identity.seq, null)
    }
}
