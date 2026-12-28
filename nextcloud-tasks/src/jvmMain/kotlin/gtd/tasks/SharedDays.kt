// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.DaySharing
import gtd.core.reportOf
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.AgeCrypto
import gtd.sync.Problem
import gtd.sync.RemoteFolder
import gtd.sync.UPLOADING
import gtd.sync.WebDavFolder
import java.time.ZoneId
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable

/**
 * Leaves one file for each day in a folder of the server, for other programs to read. They are
 * encrypted with a key that is only for them, or **without encryption** if the person prefers.
 * It is off unless the person turns it on, on one phone. Nothing comes back.
 * Calls block.
 */
class SharedDays(
    private val db: Database,
    private val account: () -> Account?,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val open: (Account) -> RemoteFolder = { WebDavFolder(it) },
) {
    @Serializable
    private data class State(
        val sharing: DaySharing,
        val folder: String,
        /** The account for which the person accepted it. */
        val place: String,
        /** The files that are there, with what they said, by their day. Empty while one is on its way, because the answer can be lost. */
        val written: Map<String, String> = emptyMap(),
        val problem: Problem? = null,
        val writtenAt: Long? = null,
        /** How many days are there, with today. */
        val days: Int = DAYS,
        /** The public half of the key of the files, which opens nothing. Null if they are not encrypted. */
        val publicHalf: String? = null,
        /** Files with an earlier key, or without any, that may be there until the server is reached. */
        val outdated: Set<String> = emptySet(),
    ) {
        fun nameOf(day: String) = if (publicHalf == null) "$day.json" else "$day.json.age"
    }

    private val crypto = AgeCrypto()

    private val lock = Any()

    val isPossible: Boolean get() = account() != null

    /** Null when it is off. */
    val sharing: DaySharing? get() = load()?.sharing
    val folder: String? get() = load()?.folder

    /** What was wrong the last time, or null if nothing. */
    val problem: Problem? get() = load()?.problem

    /** When the last file was written, in milliseconds. Null if none was, or if an older version did it. */
    val writtenAt: Long? get() = load()?.writtenAt

    /** How many days are there, with today. */
    val days: Int get() = load()?.days ?: DAYS

    /** Null when it is off, or if the files are not encrypted. */
    val publicHalf: String? get() = load()?.publicHalf

    /**
     * Turns it on, or changes what is shared, where, for how many days or how it is encrypted: for
     * whoever has the key of [publicHalf], or not at all if it is null. What was there and is no longer wanted is deleted.
     */
    fun share(sharing: DaySharing, folder: String, days: Int, publicHalf: String?): Problem? = synchronized(lock) {
        require(days in DAYS_ALLOWED)
        val server = account() ?: return Problem.NothingToJoin
        val path = pathOf(folder)
        if (!isAcceptable(path, pathOf(server.folder))) return Problem.NotWebDav
        val clean = path.joinToString("/")
        val before = load()?.takeIf { it.place == placeOf(server) }
        if (before != null && before.folder != clean) stop()?.let { return it }
        if (before != null && before.folder == clean) {
            if (before.publicHalf != publicHalf) {
                // It holds even without a connection: the person has already kept the new key.
                val there = before.written.flatMap { (day, digest) -> before.nameOf(day).let { if (digest == "") listOf(it, it + UPLOADING) else listOf(it) } }
                save(before.copy(written = emptyMap(), outdated = before.outdated + there))
            } else if (before.sharing != sharing) {
                // Those that are not written again may hold something that is no longer shared.
                val kept = recentDays(days).mapTo(HashSet()) { it.toString() }
                trying { delete(open(server.copy(folder = clean)), before.written.keys - kept) }?.let { return it }
            }
        }
        val now = if (before?.folder == clean) load() else null
        save((now ?: State(sharing, clean, placeOf(server))).copy(sharing = sharing, days = days, publicHalf = publicHalf))
        update()
    }

    /** Turns it off and deletes the files that the app left. If that fails, it stays on. */
    fun stop(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val server = account()?.takeIf { placeOf(it) == state.place }
        val problem = if (server == null) null else trying {
            val there = open(server.copy(folder = state.folder))
            delete(there, state.written.keys)
            state.outdated.forEach(there::delete)
            there.deleteIfEmpty()
        }
        if (problem == null) forget()
        problem
    }

    /** Turns it off, and leaves the files where they are. */
    fun forget() = synchronized(lock) { save(null) }

    /** Writes the days that have changed. Does nothing if it is off. */
    fun update(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val server = account() ?: return null
        if (state.place != placeOf(server)) {
            // Nobody has accepted to send anything to this other server.
            forget()
            return null
        }
        val problem = trying { write(open(server.copy(folder = state.folder)), state) }
        load()?.let { if (it.problem != problem) save(it.copy(problem = problem)) }
        problem
    }

    private fun write(there: RemoteFolder, state: State) {
        val today = today()
        // All of them, because a mark can be corrected, or come from another phone, some days later. And what
        // is moved to a private area, or deleted, cannot go on being there.
        val recent = recentDays(state.days)
        val changed = recent.mapNotNull { day ->
            val text = db.snapshot.reportOf(day, today, state.sharing).text()
            Triple("$day", text, digest(text)).takeIf { it.third != state.written["$day"] }
        }
        if (changed.isNotEmpty()) there.makeFolder()
        for ((day, text, digest) in changed) {
            load()?.let { save(it.copy(written = it.written + (day to ""))) }
            there.replace(state.nameOf(day), text.encodeToByteArray().let { if (state.publicHalf == null) it else crypto.sealFor(state.publicHalf, it) })
            load()?.let { save(it.copy(written = it.written + (day to digest), writtenAt = db.now())) }
        }
        delete(there, load()?.written.orEmpty().keys - recent.mapTo(HashSet()) { it.toString() })
        val rewritten = recent.mapTo(HashSet()) { state.nameOf("$it") }
        for (name in state.outdated) {
            if (name !in rewritten) there.delete(name)
            load()?.let { save(it.copy(outdated = it.outdated - name)) }
        }
    }

    private fun delete(there: RemoteFolder, days: Set<String>) {
        for (day in days) {
            val state = load() ?: return
            there.delete(state.nameOf(day))
            if (state.written[day] == "") there.delete(state.nameOf(day) + UPLOADING)
            load()?.let { save(it.copy(written = it.written - day)) }
        }
    }

    private fun today(): LocalDate = db.today(zone())

    /** The oldest first, so that whoever reads today's has the others up to date. */
    private fun recentDays(days: Int): List<LocalDate> = today().let { today -> (days - 1 downTo 0).map { today.minus(it, DateTimeUnit.DAY) } }

    private fun load(): State? = db.remembered(KEY)

    private fun save(state: State?) = db.remember(KEY, state)

    companion object {
        private const val KEY = "sharedDays"

        /** Today and a whole week that has ended. */
        const val DAYS = 8

        /** With only today, nobody would see how a day ended. Each one is worked out every time. */
        val DAYS_ALLOWED = 2..90

        private fun pathOf(folder: String) = folder.split('/').map { it.trim() }.filter { it.isNotEmpty() }

        /** Not among the encrypted files, where they would be in the way. If those are at the top, any folder is beside them. */
        private fun isAcceptable(path: List<String>, encrypted: List<String>) =
            path.isNotEmpty() && path.none { it == "." || it == ".." } && (encrypted.isEmpty() || path.take(encrypted.size) != encrypted)
    }
}
