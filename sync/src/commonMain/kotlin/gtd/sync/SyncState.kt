// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.log.Heads
import kotlinx.serialization.Serializable

/**
 * What a phone remembers about the folder. It contains the key, so it has to be kept encrypted by
 * the system. If it is lost, connecting again with the password is enough.
 */
@Serializable
data class SyncState(
    val epoch: String,
    val key: String,
    /** The locked key as it is in the folder, in base64, to put it back if it disappears. */
    val keyFile: String,
    /** The device that uploaded [own]. */
    val device: String = "",
    /** It has just joined, and does not know yet if it had already uploaded something. */
    val isFresh: Boolean = false,
    /** It has not left any file in the folder yet, so if the others take the folder away they do not wait for it. */
    val isUnseen: Boolean = false,
    /** It has followed the others here and has left nothing yet. If this has gone too, it cannot know where to. */
    val isArriving: Boolean = false,
    /** Files this phone has uploaded, by name. */
    val own: Map<String, OwnFile> = emptyMap(),
    /** The furthest this phone may have uploaded of its own changes, even if it was cut off. */
    val published: Long = 0,
    /** The furthest each device is known to have got, according to all the files read. */
    val known: Heads = emptyMap(),
    /** Full copies already read. */
    val readFulls: Set<String> = emptySet(),
    /** Files that could not be opened, and when that was. */
    val damaged: Map<String, Long> = emptyMap(),
    /** When this phone last checked that its files are intact on the server. */
    val lastAudit: Long = 0,
    /** A password change that has started. It counts once its key file is in the folder. */
    val next: Next? = null,
    /** The previous epoch, until it is deleted. */
    val previous: Previous? = null,
) {
    @Serializable
    data class OwnFile(
        val size: Long,
        val sha256: String,
        val at: Long,
        /** Written down before uploading; false once it has been seen in the folder. */
        val pending: Boolean = true,
        /** Only for full copies: what they contain. */
        val heads: Heads? = null,
        /** How many times something had been erased from the changes when it was written. See [gtd.core.log.ChangeLog.erasures]. */
        val erasures: Long = 0,
    )

    @Serializable
    data class Next(val epoch: String, val key: String, val keyFile: String, val own: Map<String, OwnFile>)

    @Serializable
    data class Previous(val epoch: String, val key: String)

    /** The same data and password in another folder, where nothing has been uploaded yet. */
    fun elsewhere() = SyncState(epoch, key, keyFile, device, published = published, known = known, isArriving = true)

    // Keeps the key out of logs and error messages.
    override fun toString() = "SyncState(epoch=$epoch)"
}

/** Where [SyncState] is kept. [save] has to replace it completely or not at all. */
interface StateStore {
    fun load(): SyncState?
    fun save(state: SyncState?)
}
