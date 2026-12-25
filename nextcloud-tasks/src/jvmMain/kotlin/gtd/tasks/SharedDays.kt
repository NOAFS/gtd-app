// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.DaySharing
import gtd.core.effectiveDay
import gtd.core.reportOf
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import gtd.sync.UPLOADING
import gtd.sync.WebDavFolder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Leaves one file for each day in a folder of the server, **without encryption**, for other
 * programs to read. It is off unless the person turns it on, on one phone. Nothing comes back.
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
    )

    private val lock = Any()

    val isPossible: Boolean get() = account() != null

    /** Null when it is off. */
    val sharing: DaySharing? get() = load()?.sharing
    val folder: String? get() = load()?.folder

    /** What was wrong the last time, or null if nothing. */
    val problem: Problem? get() = load()?.problem

    private fun placeOf(account: Account) = "${account.user} ${account.url}"

    /** Turns it on, or changes what is shared or where. What was there and is no longer wanted is deleted. */
    fun share(sharing: DaySharing, folder: String): Problem? = synchronized(lock) {
        val server = account() ?: return Problem.NothingToJoin
        val path = pathOf(folder)
        if (!isAcceptable(path, pathOf(server.folder))) return Problem.NotWebDav
        val clean = path.joinToString("/")
        val before = load()?.takeIf { it.place == placeOf(server) }
        if (before != null && before.folder != clean) stop()?.let { return it }
        // Those that are not written again may hold something that is no longer shared.
        if (before != null && before.folder == clean && before.sharing != sharing) {
            val recent = recentDays().mapTo(HashSet()) { it.toString() }
            trying { delete(open(server.copy(folder = clean)), before.written.keys - recent) }?.let { return it }
        }
        val now = if (before?.folder == clean) load() else null
        save(now?.copy(sharing = sharing) ?: State(sharing, clean, placeOf(server)))
        update()
    }

    /** Turns it off and deletes the files that the app left. If that fails, it stays on. */
    fun stop(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val server = account()?.takeIf { placeOf(it) == state.place }
        val problem = if (server == null) null else trying {
            val there = open(server.copy(folder = state.folder))
            delete(there, state.written.keys)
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
            // Nobody has accepted to send anything without encryption to this other server.
            forget()
            return null
        }
        val problem = trying { write(open(server.copy(folder = state.folder)), state) }
        load()?.let { if (it.problem != problem) save(it.copy(problem = problem)) }
        problem
    }

    private fun write(there: RemoteFolder, state: State) {
        val today = today()
        val since = today.minus(DAYS_KEPT, DateTimeUnit.DAY)
        // Something may have been moved to a private area, or deleted, and the older ones cannot go on saying it.
        val older = state.written.keys.map(LocalDate::parse).filter { it >= since }
        val changed = (older + recentDays()).distinct().sorted().mapNotNull { day ->
            val text = db.snapshot.reportOf(day, today, state.sharing).text()
            Triple("$day", text, digest(text)).takeIf { it.third != state.written["$day"] }
        }
        if (changed.isNotEmpty()) there.makeFolder()
        for ((day, text, digest) in changed) {
            load()?.let { save(it.copy(written = it.written + (day to ""))) }
            there.replace("$day.json", text.encodeToByteArray())
            load()?.let { save(it.copy(written = it.written + (day to digest))) }
        }
        delete(there, load()?.written.orEmpty().keys.filterTo(HashSet()) { it < "$since" })
    }

    private fun delete(there: RemoteFolder, days: Set<String>) {
        for (day in days) {
            there.delete("$day.json")
            if (load()?.written?.get(day) == "") there.delete("$day.json$UPLOADING")
            load()?.let { save(it.copy(written = it.written - day)) }
        }
    }

    private fun trying(work: () -> Unit): Problem? = try {
        work()
        null
    } catch (e: SyncException) {
        e.problem
    }

    private fun today(): LocalDate = effectiveDay(
        Instant.ofEpochMilli(db.now()).atZone(zone()).toLocalDateTime().toKotlinLocalDateTime(), db.snapshot.settings.changeHour,
    )

    /** The oldest first, so that whoever reads today's has the others up to date. */
    private fun recentDays(): List<LocalDate> = today().let { today -> (DAYS_CORRECTED downTo 0).map { today.minus(it, DateTimeUnit.DAY) } }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
        .take(12).joinToString("") { "%02x".format(it) }

    private fun load(): State? = db.local(KEY)?.let {
        try {
            json.decodeFromString<State>(it)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun save(state: State?) = db.setLocal(KEY, state?.let { json.encodeToString(it) })

    companion object {
        private const val KEY = "sharedDays"

        /** A mark can be corrected, or come from another phone, some days later. */
        const val DAYS_CORRECTED = 7
        const val DAYS_KEPT = 30
        private val json = Json { ignoreUnknownKeys = true }

        private fun pathOf(folder: String) = folder.split('/').map { it.trim() }.filter { it.isNotEmpty() }

        /** Not among the encrypted files, where they would be in the way. If those are at the top, any folder is beside them. */
        private fun isAcceptable(path: List<String>, encrypted: List<String>) =
            path.isNotEmpty() && path.none { it == "." || it == ".." } && (encrypted.isEmpty() || path.take(encrypted.size) != encrypted)
    }
}
