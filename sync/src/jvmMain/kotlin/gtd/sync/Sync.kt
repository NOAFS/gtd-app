// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.Edition
import gtd.core.log.ChangeLog
import java.util.concurrent.locks.ReentrantLock
import kotlin.io.encoding.Base64
import kotlin.concurrent.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where the key and the server's password are kept. It has to be encrypted by the system and left
 * out of the phone's backups. [save] with null deletes everything.
 */
interface SecretStore {
    /**
     * Null only if there is nothing. If there is something that cannot be read, throws
     * [UnreadableSecrets]: to be silent would look like never having been connected.
     */
    fun load(): String?
    fun save(secret: String?)
}

/** The key was lost, or the system does not give it now. */
class UnreadableSecrets(cause: Throwable? = null) : Exception("The secrets cannot be read", cause)

data class SyncStatus(
    /** Null if synchronisation is not set up, or with [Problem.ConnectionLost]. */
    val account: AccountInfo?,
    val running: Boolean = false,
    /** Last time everything was up to date, in milliseconds since 1970. */
    val lastSuccess: Long? = null,
    /** What was wrong the last time, or null if nothing. */
    val problem: Problem? = null,
    /** A folder left behind that some phone may still be using. */
    val oldFolder: String? = null,
) {
    /** Whether there is anything to do in the background. With the connection lost, to try to read it again. */
    val isOn get() = account != null || problem == Problem.ConnectionLost
}

/** What can be shown of an [Account]. */
data class AccountInfo(val server: String, val user: String, val folder: String)

/**
 * Everything the app needs to synchronise. Calls block, so they cannot be made from the main
 * thread, and are safe from any other: a second one waits for the first.
 *
 * Nothing here throws because of the network, the server or the password: it is said in the result.
 */
class Sync(
    private val log: ChangeLog,
    private val secrets: SecretStore,
    private val crypto: Crypto = AgeCrypto(),
    private val open: (Account) -> RemoteFolder = { WebDavFolder(it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Saved(
        val account: Account,
        val state: SyncState,
        val lastSuccess: Long? = null,
        val problem: Problem? = null,
        /** A change of folder that has started. It counts once it is announced in the old one. */
        val moving: Moving? = null,
        /** Folders left behind, the oldest first. */
        val old: List<Left> = emptyList(),
        /** Some folder was deleted without waiting for everybody. */
        val isSomebodyLate: Boolean = false,
    )

    /** [state] is the one for the new [folder], and [notice] the one it already had from being left before. */
    @Serializable
    private data class Moving(val folder: String, val state: SyncState, val notice: String? = null)

    /** Without the user, whose password may change. */
    @Serializable
    private data class Left(val url: String, val folder: String, val state: SyncState)

    private val lock = ReentrantLock()

    /** With its password, for the other things that the same server does. Never to be shown. */
    val account: Account? get() = lock.withLock { load()?.account }

    @Volatile
    var status: SyncStatus = savedStatus()
        private set(value) {
            field = value
            onStatus(value)
        }

    /** Called from the thread that synchronises. */
    @Volatile
    var onStatus: (SyncStatus) -> Unit = {}

    /** How far the server's clock is ahead of the phone's, in milliseconds, if it is known. */
    @Volatile
    var clockOffset: Long? = null
        private set

    /** Whether the folder already has data, to know if [join] or [create] comes next. */
    fun hasData(account: Account): Result<Boolean> = lock.withLock {
        try {
            val folder = open(account)
            (folder as? WebDavFolder)?.check()
            Result.success(engine(account, folder).hasData())
        } catch (e: SyncException) {
            Result.failure(e)
        }
    }

    /** The folder that the person means with [path]: that one if it has data, or one for the app inside it. */
    fun locate(account: Account, path: String): Result<String> {
        val chosen = segments(path)
        val inside = if (chosen.lastOrNull().equals(OWN_FOLDER, ignoreCase = true)) chosen else chosen + OWN_FOLDER
        if (inside == chosen || Edition.isTrial) return Result.success(inside.joinToString("/"))
        return try {
            val hasData = SyncEngine(log, Store(null), open(account.copy(folder = chosen.joinToString("/"))), crypto, now).hasData()
            Result.success((if (hasData) chosen else inside).joinToString("/"))
        } catch (e: SyncException) {
            Result.failure(e)
        }
    }

    /**
     * The folder of this server where the app already has data, for whoever took them to another place
     * and now connects one more device. Null if there is none, or if it is too deep to be found soon.
     * If there are several, the one with the name of the app, which is what it makes when moving. The app for
     * trying things does not look at any other, because it could be the one of the real app.
     */
    fun find(account: Account): Result<String?> = try {
        val root = open(account.copy(folder = ""))
        val end = now() + SEARCH_LASTS
        // Level by level.
        var level = listOf(emptyList<String>())
        var found: String? = null
        var looked = 0
        search@ for (depth in 0..SEARCH_DEPTH) {
            val next = ArrayList<List<String>>()
            for (path in level) {
                if (looked++ == SEARCH_FOLDERS || now() > end) break@search
                val inside = try {
                    root.list(path.joinToString("/")).orEmpty().filter { it.isFolder }
                } catch (e: SyncException) {
                    // One that this user cannot open, such as somebody else's. The first one has to work.
                    if (path.isEmpty() || e.problem !is Problem.ServerError && e.problem != Problem.AccessDenied) throw e
                    continue
                }
                if (inside.any { Epoch.isName(it.name) }) {
                    val folder = path.joinToString("/")
                    val isOwn = path.lastOrNull().equals(OWN_FOLDER, ignoreCase = true)
                    if ((isOwn || found == null && !Edition.isTrial) && engine(null, open(account.copy(folder = folder))).hasData()) {
                        found = folder
                        if (isOwn) break@search
                    }
                }
                inside.filter { !Epoch.isName(it.name) }.mapTo(next) { path + it.name }
            }
            level = next.sortedBy { !it.last().equals(OWN_FOLDER, ignoreCase = true) }
        }
        Result.success(found)
    } catch (e: SyncException) {
        Result.failure(e)
    }

    /**
     * The folder with the data for whoever connects [account]: its own or, if it is not one that the person chose ([isChosen]),
     * the one to which another device took them. Null if there are none.
     */
    fun folderWithData(account: Account, isChosen: Boolean): Result<String?> {
        val hasData = hasData(account).getOrElse { return Result.failure(it) }
        if (hasData) return Result.success(account.folder)
        val mayBeElsewhere = !isChosen && (account.folder == OWN_FOLDER || status.problem == Problem.Moved)
        return if (mayBeElsewhere) find(account) else Result.success(null)
    }

    /** The folders inside [path], to choose where to keep the data. Without those that the app makes. */
    fun folders(account: Account, path: String): Result<List<String>> = try {
        val names = open(account.copy(folder = path)).list().orEmpty().filter { it.isFolder && !Epoch.isName(it.name) }.map { it.name }
        Result.success(names.sortedBy { it.lowercase() })
    } catch (e: SyncException) {
        Result.failure(e)
    }

    /**
     * Takes everything to another [folder] of the same server, with the same password. The other
     * phones follow by themselves, and the old folder is deleted when all of them have. If it is
     * cut off, the next synchronisation either finishes it or leaves everything where it was.
     */
    fun moveTo(folder: String): SyncResult = lock.withLock {
        val before = sync()
        if (before.problem != null && before.problem != Problem.MissingChanges && before.problem !is Problem.Damaged) return before
        val saved = load() ?: return withoutAccount()
        val from = saved.account
        try {
            val to = from.copy(folder = segments(folder).joinToString("/"))
            if (to.path() == from.path()) return before
            status = savedStatus().copy(running = true)
            val here = engine(from, open(from))
            val there = engine(null, open(to))
            if (there.hasData()) throw SyncException(Problem.AlreadyCreated)
            val departure = here.prepareDeparture()
            store(load()!!.copy(moving = Moving(to.folder, departure.state, there.noticeId(departure.state.epoch))))
            there.arrive(departure)
            here.announceMove(to.path())
        } catch (e: SyncException) {
            status = savedStatus()
            return SyncResult(0, 0, e.problem)
        }
        // It sees whether the announcement is there, and goes on in the new folder.
        sync()
    }

    /** Deletes the folders left behind without waiting for the phones that have not come. */
    fun deleteOldFolders(): SyncResult = run(null, isSure = true) { it.sync() }

    /** Starts using an empty folder, with a new password. */
    fun create(account: Account, password: String): SyncResult = run(account) { it.create(password) }

    /** Uses a folder that already has data: a second phone, a reinstalled one or a new password. */
    fun join(account: Account, password: String): SyncResult = run(account) { it.join(password) }

    /** After [Problem.PasswordChanged]. */
    fun enterNewPassword(password: String): SyncResult = run(null) { it.join(password) }

    /**
     * Whether [account] leads to the folder in use, so that [reconnect] is enough. In any other one
     * there may be other data, and the way in is [join], even if the folders are called the same.
     */
    fun isSameFolder(account: Account): Boolean = lock.withLock {
        load().let { it != null && it.problem != Problem.Moved && it.account.isSamePlace(account) }
    }

    /** After [Problem.AccessDenied]: another password of the server for the same folder. */
    fun reconnect(account: Account): SyncResult = lock.withLock {
        val saved = load() ?: return withoutAccount()
        store(saved.copy(account = account))
        sync()
    }

    fun sync(): SyncResult = run(null) { it.sync() }

    /** Whether [password] is the one in use, as far as this device knows. */
    fun isPassword(password: String): Boolean = lock.withLock {
        val state = load()?.state ?: return false
        try {
            crypto.unlockKey(Base64.decode(state.keyFile), password) != null
        } catch (_: DamagedFileException) {
            false
        }
    }

    fun changePassword(password: String): SyncResult = run(null) { it.changePassword(password) }

    /** Forgets the folder. What is on the phone and what is in the folder stay as they are. */
    fun disconnect() = lock.withLock {
        secrets.save(null)
        status = SyncStatus(null)
    }

    /** Everything, in one encrypted file that [readCopy] can restore on any phone. */
    fun writeCopy(password: String): ByteArray = lock.withLock { engine(null, NoFolder).writeCopy(password) }

    /** What [writeCopyFor] needs so that [password] opens the copies. Slow on purpose. */
    internal fun lockForCopies(password: String): CopyLock =
        crypto.newKey().let { CopyLock(crypto.publicHalf(it), Base64.encode(crypto.lockKey(it, password))) }

    /** As [writeCopy], but without the password. Null if there is nothing to copy yet. */
    internal fun writeCopyFor(key: CopyLock): ByteArray? = lock.withLock {
        engine(null, NoFolder).writeCopyFor(key.publicHalf)?.let { CopyFile(Base64.decode(key.locked), it).pack() }
    }

    /** The copies that are made without asking, in the server of [account] or in a folder of the device. */
    fun periodicCopies(memory: PeriodicCopies.Memory, onDevice: (CopyPlace.Device) -> RemoteFolder) = PeriodicCopies(
        memory,
        server = { account?.let { CopyServer("${it.user} ${it.url}", it.folder) { folder -> open(it.copy(folder = folder)) } } },
        onDevice, ::lockForCopies, ::writeCopyFor, crypto::randomSuffix, now,
    )

    /** Adds what is in a copy to what is on the phone. */
    fun readCopy(password: String, bytes: ByteArray): SyncResult = lock.withLock {
        try {
            val file = CopyFile.unpack(bytes)
            val engine = engine(null, NoFolder)
            SyncResult(if (file == null) engine.readCopy(password, bytes) else engine.readCopy(password, file.key, file.data), 0)
        } catch (e: SyncException) {
            SyncResult(0, 0, e.problem)
        }
    }

    private fun run(account: Account?, isSure: Boolean = false, work: (SyncEngine) -> SyncResult): SyncResult = lock.withLock {
        var target = account ?: load()?.account ?: return withoutAccount()
        status = savedStatus().copy(running = true)
        try {
            target = finishMove(target)
            // Somebody may have moved the folder more than once while this phone was away.
            repeat(MOVES) {
                val folder = open(target)
                val engine = engine(target, folder)
                try {
                    val result = work(engine)
                    return finish(target, result.copy(received = result.received + tidyUp(engine, target, isSure)))
                } catch (e: FolderMoved) {
                    target = follow(target, e.to)
                } finally {
                    folder.serverTime?.let { clockOffset = it - now() }
                }
            }
            finish(target, SyncResult(0, 0, Problem.Moved))
        } catch (e: SyncException) {
            finish(target, SyncResult(0, 0, e.problem))
        } finally {
            if (status.running) status = status.copy(running = false)
        }
    }

    private fun savedFor(account: Account) = load()?.takeIf { it.account == account }

    /** Goes on with a change of folder that was cut off, or takes it back. Returns where the data are. */
    private fun finishMove(target: Account): Account {
        val saved = savedFor(target) ?: return target
        val moving = saved.moving ?: return target
        val to = target.copy(folder = moving.folder)
        val here = engine(target, open(target))
        val there = engine(null, open(to))
        val path = here.movedTo()
        if (path == to.path() || path == null && here.isDeserted() && there.hasData()) {
            moving.notice?.let { there.deleteNotice(moving.state.epoch, it) }
            leave(saved, to, moving.state.copy(published = maxOf(moving.state.published, saved.state.published), known = saved.state.known))
            return to
        }
        there.abandon(moving.state.epoch)
        store(saved.copy(moving = null))
        return target
    }

    /** Another phone moved the data to [path]. */
    private fun follow(target: Account, path: List<String>): Account {
        val saved = savedFor(target) ?: throw SyncException(Problem.Moved)
        val to = target.at(path)
        // The data are always there before the notice. If they have gone, only the person knows where to.
        val there = engine(null, open(to))
        if (!there.hasData() && !there.hasNotice(saved.state.epoch)) throw SyncException(Problem.Moved)
        leave(saved, to, saved.state.elsewhere())
        return to
    }

    private fun leave(saved: Saved, to: Account, state: SyncState) {
        val left = Left(saved.account.url, saved.account.folder, saved.state.elsewhere())
        store(saved.copy(account = to, state = state, moving = null, old = saved.old.filter { it.url != to.url || it.folder != to.folder } + left))
    }

    /** Returns how many changes there were still in the folders left behind. */
    private fun tidyUp(engine: SyncEngine, target: Account, isSure: Boolean): Int {
        var received = 0
        try {
            while (true) {
                val saved = savedFor(target) ?: break
                val left = saved.old.firstOrNull() ?: break
                val tidied = engine.tidyUp(open(target.copy(url = left.url, folder = left.folder)), left.state, isSure, saved.isSomebodyLate)
                received += tidied.received
                val now = savedFor(target) ?: break
                val rest = listOfNotNull(tidied.memory?.let { left.copy(state = it) }) + now.old.drop(1)
                store(now.copy(old = rest, isSomebodyLate = tidied.isSomebodyLate))
                // The next one is not deleted before: this one says how to get there.
                if (tidied.memory != null) break
            }
        } catch (_: SyncException) {
            // It does not matter today: the good folder is up to date, and it is tried every time.
        }
        return received
    }

    private fun finish(target: Account, result: SyncResult): SyncResult {
        // If connecting failed, what there was before is still in use. A wrong password is said
        // once: what is still pending is whatever made the app ask for it.
        val saved = savedFor(target)?.takeIf { result.problem != Problem.WrongPassword }
        if (saved != null) {
            store(saved.copy(problem = result.problem, lastSuccess = if (result.problem == null) now() else saved.lastSuccess))
        }
        status = savedStatus()
        return result
    }

    private fun withoutAccount(): SyncResult {
        status = savedStatus()
        return SyncResult(0, 0, status.problem ?: Problem.NothingToJoin)
    }

    private fun engine(account: Account?, folder: RemoteFolder) = SyncEngine(log, Store(account), folder, crypto, now)

    private inner class Store(private val account: Account?) : StateStore {
        override fun load(): SyncState? = this@Sync.load()?.takeIf { it.account == account }?.state

        override fun save(state: SyncState?) {
            if (account == null || state == null) return
            val before = this@Sync.load()?.takeIf { it.account == account }
            store(before?.copy(state = state) ?: Saved(account, state))
        }
    }

    private fun read(): Saved? = try {
        secrets.load()?.let { json.decodeFromString<Saved>(it) }
    } catch (e: SerializationException) {
        throw UnreadableSecrets(e)
    }

    /** To go on. What cannot be read is as good as nothing, and [savedStatus] says so. */
    private fun load(): Saved? = try {
        read()
    } catch (_: UnreadableSecrets) {
        null
    }

    private fun store(saved: Saved) = secrets.save(json.encodeToString(saved))

    private fun savedStatus(): SyncStatus = try {
        val saved = read()
        SyncStatus(
            account = saved?.account?.let { AccountInfo(it.url, it.user, it.folder) },
            lastSuccess = saved?.lastSuccess,
            problem = saved?.problem,
            oldFolder = saved?.old?.firstOrNull()?.folder,
        )
    } catch (_: UnreadableSecrets) {
        SyncStatus(null, problem = Problem.ConnectionLost)
    }

    /** For copies in a file, which do not use any folder. */
    private object NoFolder : RemoteFolder {
        override val serverTime = null
        override fun list(path: String) = error("There is no folder")
        override fun get(path: String) = error("There is no folder")
        override fun create(path: String, bytes: ByteArray) = error("There is no folder")
        override fun delete(path: String) = error("There is no folder")
        override fun makeFolder(path: String) = error("There is no folder")
        override fun deleteIfEmpty() = error("There is no folder")
    }

    companion object {
        /** The one that the app makes for itself. */
        val OWN_FOLDER get() = Edition.name
        private const val MOVES = 10
        private const val SEARCH_DEPTH = 4
        private const val SEARCH_FOLDERS = 150
        private const val SEARCH_LASTS = 20_000L
        private val json = Json { ignoreUnknownKeys = true }
    }
}
