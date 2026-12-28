// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.DaySharing
import gtd.core.DaysChoice
import gtd.core.reportOf
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.AgeCrypto
import gtd.sync.Problem
import gtd.sync.RemoteFolder
import gtd.sync.UPLOADING
import gtd.sync.WebDavFolder
import gtd.sync.isApart
import java.time.ZoneId
import java.util.Base64
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable

/**
 * What encrypts the files: the [publicHalf] of a key, which opens nothing, and the whole key [locked] with the
 * password of the person. Without the latter, as in version 0.3.24, the person keeps the key itself.
 */
class DaysKey(val publicHalf: String, val locked: ByteArray? = null)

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
        /** The whole key, encrypted with the password that only the person has, in base 64. It goes beside the files. */
        val locked: String? = null,
        val isKeyThere: Boolean = false,
        /** Files with an earlier key, or without any, that may be there until the server is reached. */
        val outdated: Set<String> = emptySet(),
    ) {
        fun nameOf(day: String) = if (publicHalf == null) "$day.json" else "$day.json.age"

        /** Everything that may be in the server, except [outdated]. */
        fun names(): List<String> {
            val halfway = written.filterValues { it == "" }.keys.map(::nameOf) + listOfNotNull(KEY_FILE.takeIf { locked != null && !isKeyThere })
            return written.keys.map(::nameOf) + listOfNotNull(KEY_FILE.takeIf { locked != null }) + halfway.map { it + UPLOADING }
        }
    }

    private val crypto = AgeCrypto()

    private val lock = Any()

    val isPossible: Boolean get() = account() != null

    val isOn: Boolean get() = load() != null

    /** What is in use or, when it is off, the last that was, so that nobody has to choose it again. Null if there was none. */
    val choice: DaysChoice? get() = load()?.let { DaysChoice(it.sharing, it.folder, it.days, it.publicHalf != null) } ?: db.remembered(LAST)

    /** Whether the files open with a password of the person, and not with a key that the app showed. */
    val hasPassword: Boolean get() = load()?.locked != null

    /** What was wrong the last time, or null if nothing. */
    val problem: Problem? get() = load()?.problem

    /** When the last file was written, in milliseconds. Null if none was, or if an older version did it. */
    val writtenAt: Long? get() = load()?.writtenAt

    /**
     * Turns it on, or changes what is shared, where, for how many days or how it is encrypted. Without a [newKey] it goes
     * on with the present one. What was there and is no longer wanted is deleted.
     */
    fun share(choice: DaysChoice, newKey: DaysKey? = null): Problem? = synchronized(lock) {
        val sharing = choice.sharing
        val days = choice.days
        require(days in DAYS_ALLOWED)
        val server = account() ?: return Problem.NothingToJoin
        if (!isApart(choice.folder, server.folder)) return Problem.NotWebDav
        val clean = pathOf(choice.folder).joinToString("/")
        val before = load()?.takeIf { it.place == placeOf(server) }
        // If there were no key, they would leave without encryption and nobody would know.
        val publicHalf = if (choice.isEncrypted) checkNotNull(newKey?.publicHalf ?: before?.publicHalf) else null
        val locked = if (publicHalf == null) null else if (newKey == null) before?.locked else newKey.locked?.let(Base64.getEncoder()::encodeToString)
        if (before != null && before.folder != clean) removeAll(server, before)?.let { return it }
        if (before != null && before.folder == clean) {
            if (before.publicHalf != publicHalf) {
                // It holds even without a connection: the person already has the new key.
                save(before.copy(written = emptyMap(), isKeyThere = false, outdated = before.outdated + before.names()))
            } else if (before.sharing != sharing) {
                // Those that are not written again may hold something that is no longer shared.
                val kept = recentDays(days).mapTo(HashSet()) { it.toString() }
                trying { delete(open(server.copy(folder = clean)), before.written.keys - kept) }?.let { return it }
            }
        }
        val now = if (before?.folder == clean) load() else null
        save((now ?: State(sharing, clean, placeOf(server))).copy(sharing = sharing, days = days, publicHalf = publicHalf, locked = locked))
        db.remember(LAST, choice.copy(folder = clean))
        update()
    }

    /** Turns it off and deletes the files that the app left. If that fails, it stays on. */
    fun stop(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val server = account()?.takeIf { placeOf(it) == state.place }
        val problem = if (server == null) null else removeAll(server, state)
        if (problem == null) forget()
        problem
    }

    private fun removeAll(server: Account, state: State): Problem? = trying {
        val there = open(server.copy(folder = state.folder))
        delete(there, state.written.keys)
        ((load() ?: state).names() + state.outdated).forEach(there::delete)
        there.deleteIfEmpty()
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
        val key = state.locked?.takeIf { !state.isKeyThere }
        if (changed.isNotEmpty() || key != null) there.makeFolder()
        if (key != null) {
            there.replace(KEY_FILE, Base64.getDecoder().decode(key))
            load()?.let { save(it.copy(isKeyThere = true)) }
        }
        for ((day, text, digest) in changed) {
            load()?.let { save(it.copy(written = it.written + (day to ""))) }
            there.replace(state.nameOf(day), text.encodeToByteArray().let { if (state.publicHalf == null) it else crypto.sealFor(state.publicHalf, it) })
            load()?.let { save(it.copy(written = it.written + (day to digest), writtenAt = db.now())) }
        }
        delete(there, load()?.written.orEmpty().keys - recent.mapTo(HashSet()) { it.toString() })
        val rewritten = recent.mapTo(HashSet()) { state.nameOf("$it") }
        if (state.locked != null) rewritten += KEY_FILE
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
        private const val LAST = "sharedDaysLast"

        /** The key of the files, encrypted with the password. */
        const val KEY_FILE = "key.age"

        /** Today and a whole week that has ended. */
        const val DAYS = 8

        /** With only today, nobody would see how a day ended. Each one is worked out every time. */
        val DAYS_ALLOWED = 2..90

        private fun pathOf(folder: String) = folder.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
