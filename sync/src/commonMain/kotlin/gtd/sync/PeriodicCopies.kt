// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Where the periodic copies go. */
@Serializable
sealed interface CopyPlace {
    /** A folder in the server with which the app synchronises. */
    @Serializable
    @SerialName("server")
    data class Server(val folder: String) : CopyPlace

    /** A folder of this device. [id] is how the system calls it, and [name] how the person does. */
    @Serializable
    @SerialName("device")
    data class Device(val id: String, val name: String) : CopyPlace
}

@Serializable
enum class CopyRate(internal val unit: DateTimeUnit.DateBased) {
    DAILY(DateTimeUnit.DAY), WEEKLY(DateTimeUnit.WEEK), MONTHLY(DateTimeUnit.MONTH)
}

data class CopyPlan(val place: CopyPlace, val rate: CopyRate = CopyRate.WEEKLY, /** How many are kept there. */ val kept: Int = 4)

/**
 * What is needed to encrypt copies without asking for the password: the [publicHalf] of a key, which opens nothing,
 * and that key [locked] with the password, which goes inside each copy.
 */
@Serializable
data class CopyLock(val publicHalf: String, val locked: String)

/** The server in use. [id] tells it from others, and [folder] is where the synchronised data are. */
class CopyServer(val id: String, val folder: String, val open: (folder: String) -> RemoteFolder)

/**
 * Leaves an encrypted copy of everything outside the app now and then, where the person says, and deletes the oldest
 * of those that it left. It never touches any other file, not even the copies of another device or of an earlier
 * installation. It is off unless the person turns it on, and each device has its own. Calls block.
 */
class PeriodicCopies(
    private val memory: Memory,
    /** Null if the app does not synchronise. */
    private val server: () -> CopyServer?,
    private val onDevice: (CopyPlace.Device) -> RemoteFolder,
    private val lockWith: (password: String) -> CopyLock,
    /** Null while there is nothing to copy. */
    private val write: (CopyLock) -> ByteArray?,
    private val suffix: () -> String,
    private val now: () -> Long,
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
    /** What this device remembers of them. */
    interface Memory {
        var text: String?
    }

    @Serializable
    private data class State(
        val place: CopyPlace,
        /** The server for which the person accepted it. */
        val server: String?,
        val rate: CopyRate,
        val kept: Int,
        val lock: CopyLock,
        /** When it was turned on, in milliseconds. */
        val since: Long,
        /** The copies that are there, the oldest first. */
        val written: List<String> = emptyList(),
        /** One that was on its way, whole or not. */
        val unfinished: String? = null,
        val last: Long? = null,
        val problem: Problem? = null,
        val triedAt: Long? = null,
    )

    data class Status(
        /** Null when it is off. */
        val plan: CopyPlan? = null,
        /** When the last copy was made, in milliseconds. */
        val last: Long? = null,
        /** What was wrong the last time, or null if nothing. */
        val problem: Problem? = null,
        /** It has been failing for days, so the person has to know. */
        val isLate: Boolean = false,
    )

    private val lock = Any()

    val status: Status
        get() {
            // The screens read it, so it does not wait for a copy that is being made.
            val state = load() ?: return Status()
            val isLate = state.problem != null && dayOf(now()) > dayOf(state.last ?: state.since).next(state.rate).plus(PATIENCE, DateTimeUnit.DAY)
            return Status(CopyPlan(state.place, state.rate, state.kept), state.last, state.problem, isLate)
        }

    /** Turns it on with [password], or takes it as the one for the copies to come. Makes one at once. */
    fun turnOn(plan: CopyPlan, password: String): Problem? = synchronized(lock) { trying { change(plan, lockWith(password))?.let { throw SyncException(it) } } }

    /** Changes where, how often or how many, with the same password. What was in another place stays there. */
    fun change(plan: CopyPlan): Problem? = synchronized(lock) { change(plan, load()?.lock ?: return null) }

    private fun change(plan: CopyPlan, key: CopyLock): Problem? {
        require(plan.kept in KEPT_ALLOWED)
        val place = plan.place
        val id = if (place is CopyPlace.Server) {
            val there = server() ?: return Problem.NothingToJoin
            if (!isApart(place.folder, there.folder)) return Problem.NotWebDav
            there.id
        } else {
            null
        }
        val before = load()
        val isSamePlace = before != null && before.place == place && before.server == id
        val isNew = !isSamePlace || before.lock != key
        val state = if (isSamePlace) before else State(place, id, plan.rate, plan.kept, key, now())
        save(state.copy(rate = plan.rate, kept = plan.kept, lock = key))
        return if (isNew) copyNow() else update()
    }

    /** Turns it off. The copies stay where they are. */
    fun stop() = synchronized(lock) { memory.text = null }

    /** Makes a copy if it is time. After a failure it is not tried again until some time later. */
    fun update(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val last = state.last?.let(::dayOf)
        val today = dayOf(now())
        // If the clock was ahead when the last one was made, it says nothing.
        if (last != null && today in last..<last.next(state.rate)) return null
        val hasJustFailed = state.problem != null && state.triedAt != null && now() - state.triedAt in 0..<PAUSE
        if (hasJustFailed) state.problem else copyNow()
    }

    fun copyNow(): Problem? = synchronized(lock) {
        val state = load() ?: return null
        val problem = trying { copy(open(state)) }
        load()?.let { save(it.copy(problem = problem, triedAt = now())) }
        problem
    }

    /** What went wrong with [work], or null if nothing. What nobody expected cannot close the app from the background. */
    private fun trying(work: () -> Unit): Problem? = try {
        work()
        null
    } catch (e: SyncException) {
        e.problem
    } catch (e: Exception) {
        failed(e)
    } catch (e: OutOfMemoryError) {
        failed(e)
    }

    private fun failed(e: Throwable): Problem {
        println("A copy could not be made: ${e.stackTraceToString()}")
        return Problem.PhoneFailed(e::class.simpleName.orEmpty())
    }

    private fun open(state: State): RemoteFolder = when (val place = state.place) {
        is CopyPlace.Device -> onDevice(place)
        // Nobody has accepted to send anything to another server.
        is CopyPlace.Server -> (server()?.takeIf { it.id == state.server } ?: throw SyncException(Problem.NothingToJoin)).open(place.folder)
    }

    private fun copy(there: RemoteFolder) {
        // Without a connection, or without the folder, it is known before working out anything.
        there.makeFolder()
        load()?.unfinished?.let { name ->
            there.delete(name + UPLOADING)
            there.delete(name)
            load()?.let { save(it.copy(unfinished = null)) }
        }
        val bytes = write(load()?.lock ?: return) ?: return
        val moment = now()
        val name = nameAt(moment)
        load()?.let { save(it.copy(unfinished = name)) }
        there.replace(name, bytes)
        // A copy that cannot be opened is found out when it is too late.
        if (there.get(name)?.contentEquals(bytes) != true) throw SyncException(Problem.ServerAltersFiles)
        load()?.let { save(it.copy(unfinished = null, written = it.written + name, last = moment)) }
        // Only now, so that there is always one that is whole.
        while (true) {
            val state = load() ?: return
            val oldest = state.written.firstOrNull()?.takeIf { state.written.size > state.kept } ?: return
            there.delete(oldest)
            save(state.copy(written = state.written - oldest))
        }
    }

    private fun nameAt(moment: Long): String {
        val time = Instant.fromEpochMilliseconds(moment).toLocalDateTime(zone())
        fun two(n: Int) = n.toString().padStart(2, '0')
        // The end is for two devices that share the folder.
        return "urdimbre-${time.date}-${two(time.hour)}${two(time.minute)}-${suffix()}.urdimbre"
    }

    private fun dayOf(moment: Long): LocalDate = Instant.fromEpochMilliseconds(moment).toLocalDateTime(zone()).date

    private fun LocalDate.next(rate: CopyRate): LocalDate = plus(1, rate.unit)

    /** What cannot be understood is as good as nothing. */
    private fun load(): State? = memory.text?.let {
        try {
            json.decodeFromString<State>(it)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun save(state: State) {
        memory.text = json.encodeToString(state)
    }

    companion object {
        val KEPT_ALLOWED = 1..60

        /** In days, before saying that it does not work. */
        private const val PATIENCE = 2
        private const val PAUSE = 60 * 60 * 1000L
        private val json = Json { ignoreUnknownKeys = true }
    }
}
