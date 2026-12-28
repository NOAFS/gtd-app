// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.assistant

import gtd.core.effectiveDay
import gtd.data.Database
import gtd.desktop.DataKey
import gtd.desktop.DerivedKey
import gtd.desktop.DesktopSecrets
import gtd.desktop.EncryptedDriver
import gtd.desktop.EncryptedFiles
import gtd.desktop.Home
import gtd.desktop.KeyLost
import gtd.sync.Account
import gtd.sync.PostQuantum
import gtd.sync.Problem
import gtd.sync.RemoteFolder
import gtd.sync.Sync
import gtd.sync.WebDavFolder
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.LocalDateTime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What this computer keeps, in a folder that only its user can read, encrypted with a key that the
 * system keeps. Each call opens it and closes it, one at a time, because several assistants can be open at once.
 */
class Session(
    private val home: File,
    private val open: (Account) -> RemoteFolder = { WebDavFolder(it) },
    private val now: () -> Long = System::currentTimeMillis,
    private val keyOf: (Home) -> DataKey = { DataKey(it) },
) {
    @Serializable
    data class Settings(val privatePlaces: Set<String> = emptySet(), val privateInbox: Boolean = false, val requiresPostQuantum: Boolean = false, val token: String? = null)

    private val files = Home(home, data = home)
    private val dataKey = keyOf(files)
    private val secretFile = File(home, "sync.secret")
    private val settingsFile = File(home, "settings.json")

    /** The secrets of the versions that did not encrypt anything here. */
    private val oldSecretFile = File(home, "secret.json")

    init {
        // In turn too: Windows does not let anyone replace a file while it is being read, nor read it while it is replaced.
        alone { }
    }

    var settings: Settings
        get() = if (settingsFile.exists()) json.decodeFromString(settingsFile.readText()) else Settings()
        private set(value) = files.write(settingsFile.name, json.encodeToString(value).encodeToByteArray())

    /** Reads and writes in one turn, or two programs at once would undo what the other has hidden. Not inside [use]. */
    fun change(how: (Settings) -> Settings) = alone { settings = how(settings) }

    val isConnected: Boolean get() = secretFile.exists() || oldSecretFile.exists()

    /** There is no keyring, so whoever copies the folder takes the key too. */
    val isKeyNextToTheData: Boolean get() = dataKey.isNextToTheData

    /** Asks the server whether there is something that is only put right by connecting again, which keeps what is hidden. */
    val needsConnecting: Boolean
        get() = use { _, sync -> sync.sync().problem in setOf(Problem.Moved, Problem.AccessDenied, Problem.PasswordChanged, Problem.ConnectionLost) }

    /** Runs [work] with the data, while no other program uses them. */
    fun <T> use(work: (Database, Sync) -> T): T = alone {
        // It is asked for each time, because another program may have connected again with a new one.
        val key = try {
            dataKey.openOrCreate()!!
        } catch (e: KeyLost) {
            throw ToolException(
                "The system does not give the key of the data on this computer. If its keyring is closed, open it and try again. " +
                    "If not, run urdimbre-assistant disconnect and connect again: the data are in your server.",
            )
        }
        val secrets = DesktopSecrets(files, DerivedKey(key))
        encryptOld(key, secrets)
        Database(EncryptedDriver(key), File(home, EncryptedFiles.NAME).path, now).use { db -> work(db, Sync(db, secrets, open = open, now = now)) }
    }

    /** What the versions until 0.3.23 left. Cut off at any point, the next time it goes on. */
    private fun encryptOld(key: ByteArray, secrets: DesktopSecrets) {
        EncryptedFiles(home, key, now).encrypt { plain -> Database(plain, File(home, "gtd.db").path, now).close() }
        if (oldSecretFile.exists()) {
            secrets.save(oldSecretFile.readText())
            oldSecretFile.delete()
        }
    }

    /** Every way of using the server goes through here, and another program may have changed it. */
    private fun obeyPostQuantum() {
        PostQuantum.isRequired = settings.requiresPostQuantum
    }

    /** The lock on the file is for other programs, and the other one for this. */
    private fun <T> alone(work: () -> T): T = synchronized(THIS_PROGRAM) {
        FileChannel.open(File(home, "lock").toPath(), CREATE, WRITE).use { channel -> channel.lock().use { obeyPostQuantum(); work() } }
    }

    /**
     * Forgets everything on this computer, except which places are hidden, by their ids: whoever has
     * to connect again would not notice that the assistant sees them. The folder stays as it is.
     */
    fun forget() = alone {
        dataKey.forget()
        val kept = if (settingsFile.exists()) setOf("lock", settingsFile.name) else setOf("lock")
        home.listFiles().orEmpty().filter { it.name !in kept }.forEach { it.deleteRecursively() }
        if (settingsFile.exists()) settings = settings.copy(token = null)
    }

    fun today(db: Database): LocalDate =
        effectiveDay(LocalDateTime.now().toKotlinLocalDateTime(), db.snapshot.settings.changeHour)

    /** Brings what is new, runs [tool] and sends what it has written. */
    fun call(tool: String, arguments: JsonObject, by: String): JsonObject {
        if (!isConnected) throw ToolException("This computer is not connected. The person has to run: urdimbre-assistant connect")
        return use { db, sync -> call(db, sync, tool, arguments, by) }
    }

    private fun call(db: Database, sync: Sync, tool: String, arguments: JsonObject, by: String): JsonObject {
        val last = sync.status.lastSuccess
        val problem = if (last != null && now() - last in 0 until FRESH_MILLIS) null else sync.sync().problem
        val settings = settings
        val before = db.heads()
        val result = Tools(db, Privacy(settings.privatePlaces, settings.privateInbox), today(db)).call(tool, arguments, by)
        val warning = when {
            db.heads() != before -> sync.sync().problem?.let { "It is saved on this computer, but it has not reached the phone yet: ${explain(it)}" }
            problem != null -> "This may be out of date: ${explain(problem)}"
            else -> null
        }
        return if (warning == null) result else JsonObject(result + ("warning" to JsonPrimitive(warning)))
    }

    private companion object {
        val THIS_PROGRAM = Any()
        const val FRESH_MILLIS = 60_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}

fun explain(problem: Problem): String = when (problem) {
    Problem.Offline -> "there is no connection with the server"
    Problem.ServerBusy -> "the server is busy"
    Problem.AccessDenied -> "the server does not accept that user and password"
    Problem.ConnectionLost -> "what was saved about the connection cannot be read; connect again"
    Problem.NoSpace -> "there is no space left on the server"
    Problem.NotWebDav -> "there is no Nextcloud or WebDAV folder at that address"
    Problem.NotSecure -> "the address has to start with https"
    Problem.BadCertificate -> "the certificate of the server is not trusted"
    Problem.NotPostQuantum -> "the server cannot make post-quantum connections, and you require them; to stop: urdimbre-assistant post-quantum optional"
    is Problem.ServerError -> "the server answered with an error (${problem.code})"
    Problem.WrongPassword -> "that password does not open the data"
    Problem.PasswordChanged -> "the encryption password has changed; connect again"
    Problem.AlreadyCreated -> "the folder already has data"
    Problem.NothingToJoin -> "the folder has no data; connect the phone first"
    Problem.UpdateNeeded -> "the phone has a newer version; update this program"
    is Problem.Damaged -> "some files on the server are damaged (${problem.files})"
    Problem.MissingChanges -> "some changes have not been uploaded by another phone yet"
    Problem.Moved -> "the data were moved to a folder that this user cannot reach; connect again"
    is Problem.PhoneFailed -> "something failed on this computer (${problem.what})"
    Problem.ServerAltersFiles -> "the server alters the files when saving them"
}
