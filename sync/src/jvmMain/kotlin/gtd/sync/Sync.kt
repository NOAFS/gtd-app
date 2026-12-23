// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.log.ChangeLog
import java.util.concurrent.locks.ReentrantLock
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
    )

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

    /** Starts using an empty folder, with a new password. */
    fun create(account: Account, password: String): SyncResult = run(account) { it.create(password) }

    /** Uses a folder that already has data: a second phone, a reinstalled one or a new password. */
    fun join(account: Account, password: String): SyncResult = run(account) { it.join(password) }

    /** After [Problem.PasswordChanged]. */
    fun enterNewPassword(password: String): SyncResult = run(null) { it.join(password) }

    /** After [Problem.AccessDenied]: another password of the server for the same folder. */
    fun reconnect(account: Account): SyncResult = lock.withLock {
        val saved = load() ?: return withoutAccount()
        store(saved.copy(account = account))
        sync()
    }

    fun sync(): SyncResult = run(null) { it.sync() }

    fun changePassword(password: String): SyncResult = run(null) { it.changePassword(password) }

    /** Forgets the folder. What is on the phone and what is in the folder stay as they are. */
    fun disconnect() = lock.withLock {
        secrets.save(null)
        status = SyncStatus(null)
    }

    /** Everything, in one encrypted file that [readCopy] can restore on any phone. */
    fun writeCopy(password: String): ByteArray = lock.withLock { engine(null, NoFolder).writeCopy(password) }

    /** Adds what is in a copy to what is on the phone. */
    fun readCopy(password: String, bytes: ByteArray): SyncResult = lock.withLock {
        try {
            SyncResult(engine(null, NoFolder).readCopy(password, bytes), 0)
        } catch (e: SyncException) {
            SyncResult(0, 0, e.problem)
        }
    }

    private fun run(account: Account?, work: (SyncEngine) -> SyncResult): SyncResult = lock.withLock {
        val target = account ?: load()?.account ?: return withoutAccount()
        status = savedStatus().copy(running = true)
        try {
            val folder = open(target)
            val result = try {
                work(engine(target, folder))
            } finally {
                folder.serverTime?.let { clockOffset = it - now() }
            }
            finish(target, result)
        } catch (e: SyncException) {
            finish(target, SyncResult(0, 0, e.problem))
        } finally {
            if (status.running) status = status.copy(running = false)
        }
    }

    private fun finish(target: Account, result: SyncResult): SyncResult {
        // If connecting failed, what there was before is still in use. A wrong password is said
        // once: what is still pending is whatever made the app ask for it.
        val saved = load()?.takeIf { it.account == target && result.problem != Problem.WrongPassword }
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
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
