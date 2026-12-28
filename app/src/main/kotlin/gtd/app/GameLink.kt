// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.GameDays
import gtd.core.GameState
import gtd.sync.SecretStore
import gtd.sync.UnreadableSecrets
import gtd.ui.GameControl
import gtd.ui.GameProblem
import gtd.ui.GameStep
import gtd.ui.GameView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** An app of the phone: its [name] for Android, and the fingerprint of the [certificate] it is signed with. */
data class GameApp(val name: String, val certificate: String) {
    /** Whether the one that is installed is still this one, also if it has renewed its certificate as Android asks. */
    fun isInstalled(packages: PackageManager): Boolean = certificate in certificatesOf(packages, name)

    companion object {
        /** Null if [name] is not the only app of [uid], or if it is signed by several at once, as nearly none is. */
        fun of(packages: PackageManager, name: String, uid: Int): GameApp? {
            if (packages.getPackagesForUid(uid)?.singleOrNull() != name) return null
            return certificatesOf(packages, name).lastOrNull()?.let { GameApp(name, it) }
        }

        /** The one it has now is the last. The ones before are those that it renewed, and Android checks that it did. */
        private fun certificatesOf(packages: PackageManager, name: String): List<String> = try {
            packages.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.takeIf { !it.hasMultipleSigners() }
                ?.signingCertificateHistory.orEmpty().map { hexOf(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
        } catch (_: PackageManager.NameNotFoundException) {
            emptyList()
        }
    }
}

private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
private fun bytesOf(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/**
 * The connection with a game on the same phone, as docs/game.md explains. It is off until the person
 * begins it, and while it is off no other app can even call [GameProvider].
 */
class GameLink(
    private val context: Context,
    private val secrets: SecretStore,
    private val scope: CoroutineScope,
    /** What there is to read, with the tags that it is given, and without saying when each day changed. */
    private val read: (tags: Set<String>) -> GameDays,
    /** What this phone keeps of the connection, besides the keys. */
    private val memory: Memory,
    private val clock: () -> Long = System::currentTimeMillis,
) : GameControl {
    interface Memory {
        /** When each day changed. */
        var text: String?

        /** The ids of the tags that the person shares. */
        var tags: Set<String>
    }

    private class Paired(val app: GameApp, val keys: GameKeys)

    /** What there is from the moment the person begins until the code is accepted. */
    private class Pairing {
        var app: GameApp? = null
        var handshake: GameCrypto.Handshake? = null
        var keys: GameKeys? = null
        var code: String? = null
    }

    private var paired: Paired? = null
    private var pairing: Pairing? = null
    private var closing: Job? = null

    /** The key of the system failed. It can be for a moment, so nothing is deleted. */
    private var isUnreadable = false

    override var view by mutableStateOf(GameView())
        private set

    init {
        load()
        // If Android stopped the app halfway through connecting, the door was left open.
        openDoor(paired != null || isUnreadable)
        show()
    }

    private fun load() {
        isUnreadable = false
        try {
            val parts = secrets.load()?.split('\n') ?: return
            paired = Paired(GameApp(parts[0], parts[1]), GameKeys(bytesOf(parts[2]), bytesOf(parts[3])))
        } catch (_: UnreadableSecrets) {
            isUnreadable = true
        }
    }

    /** Tries again if the key could not be read before. */
    private fun isReadable(): Boolean {
        if (!isUnreadable) return true
        load()
        show()
        return !isUnreadable
    }

    private fun openDoor(isOpen: Boolean) = context.packageManager.setComponentEnabledSetting(
        ComponentName(context, GameProvider::class.java),
        if (isOpen) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        PackageManager.DONT_KILL_APP,
    )

    private fun show() {
        val app = paired?.app ?: pairing?.takeIf { it.code != null }?.app
        val step = when {
            paired != null || isUnreadable -> GameStep.CONNECTED
            pairing?.code != null -> GameStep.COMPARING
            pairing != null -> GameStep.WAITING
            else -> GameStep.OFF
        }
        view = GameView(
            step, app?.let(::labelOf), app?.name, pairing?.code,
            view.state.takeIf { paired != null }, if (isUnreadable) GameProblem.UNREADABLE else view.problem.takeIf { paired != null && it != GameProblem.UNREADABLE },
            memory.tags,
        )
    }

    private fun labelOf(app: GameApp): String = runCatching {
        context.packageManager.run { getApplicationLabel(getApplicationInfo(app.name, 0)) }.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(60)
    }.getOrNull()?.ifEmpty { null } ?: app.name

    // What the person does

    @Synchronized
    override fun start() {
        if (paired != null || isUnreadable) return
        pairing = Pairing()
        openDoor(true)
        closing?.cancel()
        closing = scope.launch {
            delay(TIME_TO_CONNECT)
            cancel()
        }
        show()
    }

    @Synchronized
    override fun cancel() {
        if (pairing == null) return
        pairing = null
        closing?.cancel()
        openDoor(false)
        show()
    }

    /** With the [code] that the person saw, in case it has just changed. */
    @Synchronized
    override fun accept(code: String): Boolean {
        val pairing = pairing?.takeIf { it.code == code } ?: return false
        val app = pairing.app ?: return false
        val keys = pairing.keys ?: return false
        try {
            secrets.save(listOf(app.name, app.certificate, hexOf(keys.toGame), hexOf(keys.toUrdimbre)).joinToString("\n"))
        } catch (e: Exception) {
            Log.w("gtd", "The connection with the game cannot be saved: ${e.javaClass.simpleName}")
            return false
        }
        paired = Paired(app, keys)
        this.pairing = null
        closing?.cancel()
        show()
        return true
    }

    @Synchronized
    override fun disconnect() {
        openDoor(false)
        paired = null
        isUnreadable = false
        runCatching { secrets.save(null) }.onFailure { Log.w("gtd", "The connection with the game cannot be deleted: ${it.javaClass.simpleName}") }
        memory.text = null
        // They were chosen for this game, and another one begins with none.
        memory.tags = emptySet()
        show()
    }

    @Synchronized
    override fun shareTag(id: String, isShared: Boolean) {
        if (paired == null) return
        memory.tags = if (isShared) memory.tags + id else memory.tags - id
        show()
        scope.launch { note() }
    }

    // What the game asks for

    /** [caller] is who Android says it is. Not for the main thread. */
    @Synchronized
    fun answer(caller: GameApp, method: String, extras: Bundle): Bundle {
        if (!isReadable()) return error(NOT_READY)
        return when (method) {
            "pair_start" -> pairStart(caller, extras)
            "pair_finish" -> pairFinish(caller, extras)
            "pair_status" -> when {
                isPaired(caller) -> answer { putString("state", "accepted") }
                pairing?.let { it.app == caller && it.code != null } == true -> answer { putString("state", "waiting") }
                else -> error(NOT_PAIRING)
            }
            "days" -> days(caller, extras)
            else -> error(if (isPaired(caller)) BAD_REQUEST else NOT_PAIRED)
        }
    }

    /** By its certificate as it is now, or by an earlier one that Android still gives as good. */
    private fun isPaired(caller: GameApp): Boolean {
        val app = paired?.app ?: return false
        return app.name == caller.name && app.isInstalled(context.packageManager)
    }

    private fun pairStart(caller: GameApp, extras: Bundle): Bundle {
        val pairing = pairing ?: return error(NOT_PAIRING)
        // The first one to call stays, and the person sees which one it is.
        if (pairing.app != null && pairing.app != caller) return error(BUSY)
        val commitment = extras.getByteArray("commitment")?.takeIf { it.size == 32 } ?: return error(BAD_REQUEST)
        val handshake = GameCrypto.Handshake(commitment)
        pairing.app = caller
        pairing.handshake = handshake
        pairing.keys = null
        pairing.code = null
        show()
        return answer {
            putByteArray("key", handshake.key)
            putByteArray("nonce", handshake.nonce)
        }
    }

    private fun pairFinish(caller: GameApp, extras: Bundle): Bundle {
        val pairing = pairing?.takeIf { it.app == caller } ?: return error(NOT_PAIRING)
        // Each handshake serves once: with several tries another code could be looked for.
        val handshake = pairing.handshake ?: return error(NOT_PAIRING)
        pairing.handshake = null
        val key = extras.getByteArray("key")?.takeIf { it.size <= 200 } ?: return error(BAD_REQUEST)
        val nonce = extras.getByteArray("nonce") ?: return error(BAD_REQUEST)
        val (keys, code) = try {
            handshake.finish(key, nonce)
        } catch (_: GeneralSecurityException) {
            return error(BAD_REQUEST)
        }
        pairing.keys = keys
        pairing.code = code
        show()
        return answer { putString("state", "waiting") }
    }

    private fun days(caller: GameApp, extras: Bundle): Bundle {
        val keys = paired?.keys?.takeIf { isPaired(caller) } ?: return error(NOT_PAIRED)
        val request = extras.getByteArray("request")?.takeIf { it.size == GameCrypto.NONCE_BYTES } ?: return error(BAD_REQUEST)
        val count = extras.getInt("days", GameDays.MOST_DAYS).coerceIn(1, GameDays.MOST_DAYS)
        val text = seen().run { copy(days = days.takeLast(count)) }.text()
        return answer { putByteArray("data", GameCrypto.seal(keys.toGame, "days", request, text)) }
    }

    /** Looks at whether some day has changed, to be able to say when. Not for the main thread. */
    @Synchronized
    fun note() {
        if (paired != null) seen()
    }

    /** What there is to read, each day with the moment in which it was first seen as it is now. */
    private fun seen(): GameDays {
        val old = memory.text
        val before = old.orEmpty().lines().map { it.split(' ', limit = 3) }.filter { it.size == 3 }.associateBy { it[0] }
        val time = clock()
        val lines = ArrayList<String>()
        val now = read(memory.tags)
        val days = now.days.map { day ->
            val what = "${day.complete} ${day.resting} " + (day.counts.entries + day.tagCounts.entries).joinToString(" ") { (level, it) -> "$level:${it.done}/${it.planned}" }
            val known = before[day.day.toString()]
            val last = known?.get(1)?.toLongOrNull()
            // It always goes forward, even if the clock of the phone goes back.
            val updated = if (last != null && known[2] == what) last else maxOf(time, (last ?: 0) + 1)
            lines += "${day.day} $updated $what"
            day.copy(updated = Instant.ofEpochMilli(updated).toString())
        }
        val text = lines.joinToString("\n")
        if (text != old) memory.text = text
        return now.copy(days = days)
    }

    // What is read from the game

    /** A game that does not answer keeps its thread, so no other is given to it until it does. */
    private val isReading = AtomicBoolean()

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        val paired = synchronized(this@GameLink) { if (isReadable()) paired else null } ?: return@withContext
        val (state, problem) = readGame(paired)
        synchronized(this@GameLink) {
            if (this@GameLink.paired === paired) view = view.copy(state = state ?: view.state, problem = problem)
        }
    }

    private fun readGame(paired: Paired): Pair<GameState?, GameProblem?> {
        val packages = context.packageManager
        val authority = "${paired.app.name}.urdimbre"
        if (runCatching { packages.getApplicationInfo(paired.app.name, 0) }.isFailure) return null to GameProblem.NOT_INSTALLED
        if (!paired.app.isInstalled(packages)) return null to GameProblem.ANOTHER_APP
        // Any app can take an address that nobody has, also this one.
        if (packages.resolveContentProvider(authority, 0)?.packageName != paired.app.name) return null to GameProblem.NO_ANSWER
        if (!isReading.compareAndSet(false, true)) return null to GameProblem.NO_ANSWER
        val result = CompletableFuture<Pair<GameState?, GameProblem?>>()
        thread(name = "game", isDaemon = true) {
            result.complete(
                try {
                    ask(paired, authority)
                } catch (e: Exception) {
                    Log.w("gtd", "The game does not answer well: ${e.javaClass.simpleName}")
                    null to GameProblem.NO_ANSWER
                } finally {
                    isReading.set(false)
                },
            )
        }
        return runCatching { result.get(TIME_TO_ANSWER, TimeUnit.SECONDS) }.getOrDefault(null to GameProblem.NO_ANSWER)
    }

    private fun ask(paired: Paired, authority: String): Pair<GameState?, GameProblem?> {
        val request = GameCrypto.nonce()
        // Unstable: with the usual way, Android would close this app if the game closes while it answers.
        val client = context.contentResolver.acquireUnstableContentProviderClient(Uri.parse("content://$authority")) ?: return null to GameProblem.NO_ANSWER
        val answer = client.use { it.call("state", null, Bundle().apply { putInt("version", VERSION); putByteArray("request", request) }) }
        answer ?: return null to GameProblem.NO_ANSWER
        if (answer.getString("error") == NOT_PAIRED) return null to GameProblem.DISCONNECTED
        val data = answer.getByteArray("data")?.takeIf { it.size <= MOST_BYTES } ?: return null to GameProblem.NO_ANSWER
        return GameState.read(GameCrypto.open(paired.keys.toUrdimbre, "state", request, data)) to null
    }

    companion object {
        const val VERSION = 1
        const val NOT_PAIRED = "not_paired"
        const val NOT_PAIRING = "not_pairing"
        const val BUSY = "busy"
        const val BAD_REQUEST = "bad_request"
        const val NOT_READY = "not_ready"
        const val FAILED = "failed"

        private const val TIME_TO_CONNECT = 10 * 60_000L
        private const val TIME_TO_ANSWER = 5L
        private const val MOST_BYTES = 64 * 1024

        private fun answer(what: Bundle.() -> Unit) = Bundle().apply { putInt("version", VERSION) }.apply(what)

        fun error(code: String) = answer { putString("error", code) }
    }
}
