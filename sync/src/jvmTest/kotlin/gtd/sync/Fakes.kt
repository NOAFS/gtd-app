// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.log.Body
import gtd.core.log.Change
import gtd.core.log.ChangeLog
import gtd.core.log.Heads
import kotlin.random.Random
import kotlinx.serialization.json.JsonPrimitive

/** The part of the database that synchronisation uses, as strict as the contract says. */
class MemoryLog(override var device: String, private val newDevice: () -> String) : ChangeLog {
    val all = sortedMapOf<String, MutableList<Change>>()

    fun write(text: String) {
        val own = all.getOrPut(device) { ArrayList() }
        own += Change(device, own.size + 1L, own.size + 1L, Body.Set("action", text, "name", JsonPrimitive(text)))
    }

    /** What was written, without saying by which device. */
    fun texts(): List<String> = all.values.flatten().map { (it.body as Body.Set).id }.sorted()

    fun copy() = MemoryLog(device, newDevice).also { new -> all.forEach { (d, c) -> new.all[d] = ArrayList(c) } }

    override fun heads(): Heads = all.mapValues { it.value.size.toLong() }

    override fun changes(device: String, afterSeq: Long, limit: Int): List<Change> =
        all[device].orEmpty().drop(afterSeq.toInt()).take(limit)

    override fun receive(changes: List<Change>) {
        val new = all.mapValuesTo(sortedMapOf<String, MutableList<Change>>()) { ArrayList(it.value) }
        for (change in changes) {
            check(change.device != device) { "Its own changes cannot come from outside" }
            val known = new.getOrPut(change.device) { ArrayList() }
            if (change.seq <= known.size) continue
            check(change.seq == known.size + 1L) { "Changes are missing before $change" }
            known += change
        }
        all.putAll(new)
    }

    override fun renewDevice(keep: Long) {
        val own = all[device].orEmpty()
        val moved = own.drop(keep.toInt())
        if (keep > 0) all[device] = own.take(keep.toInt()).toMutableList() else all.remove(device)
        device = newDevice()
        if (moved.isNotEmpty()) {
            all[device] = moved.mapIndexedTo(ArrayList()) { i, c -> c.copy(device = device, seq = i + 1L) }
        }
    }
}

/** A server in memory. With [failures], any call can be cut off, before or after having an effect. */
class MemoryFolder(private val clock: () -> Long) : RemoteFolder {
    class Stored(val bytes: ByteArray, val modified: Long)

    val files = sortedMapOf<String, Stored>()
    private val folders = sortedSetOf<String>()
    var failures: Random? = null
    var calls = 0
    var downloaded = 0L

    /** Fails after this many more calls. */
    var failAfter = Int.MAX_VALUE

    override val serverTime get() = clock()

    private fun <T> call(work: () -> T): T {
        calls++
        if (failAfter-- <= 0) throw SyncException(Problem.Offline)
        val dice = failures?.nextInt(100) ?: 99
        if (dice < 4) throw SyncException(Problem.Offline)
        val result = work()
        if (dice < 8) throw SyncException(Problem.Offline)
        return result
    }

    override fun list(path: String): List<RemoteFile>? = call {
        val prefix = if (path.isEmpty()) "" else "$path/"
        if (path.isNotEmpty() && path !in folders) return@call null
        folders.filter { it.startsWith(prefix) && it != path && '/' !in it.removePrefix(prefix) }
            .map { RemoteFile(it.removePrefix(prefix), true, 0, null) } +
            files.filterKeys { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
                .map { (p, f) -> RemoteFile(p.removePrefix(prefix), false, f.bytes.size.toLong(), f.modified) }
    }

    override fun get(path: String) = call { files[path]?.bytes?.copyOf()?.also { downloaded += it.size } }

    override fun create(path: String, bytes: ByteArray) = call {
        check(path.substringBeforeLast('/') in folders) { "There is no folder for $path" }
        if (path in files) false else { files[path] = Stored(bytes.copyOf(), clock()); true }
    }

    override fun delete(path: String) = call {
        folders.removeAll { it == path || it.startsWith("$path/") }
        files.keys.removeAll { it == path || it.startsWith("$path/") }
        Unit
    }

    override fun makeFolder(path: String) = call {
        if (path.isNotEmpty()) folders += path
    }

    override fun deleteIfEmpty() = Unit

    /** One folder of this server. */
    fun at(root: String) = object : RemoteFolder {
        override val serverTime get() = this@MemoryFolder.serverTime
        private fun full(path: String) = listOf(root, path).filter { it.isNotEmpty() }.joinToString("/")
        override fun list(path: String) = this@MemoryFolder.list(full(path))
        override fun get(path: String) = this@MemoryFolder.get(full(path))
        override fun create(path: String, bytes: ByteArray) = this@MemoryFolder.create(full(path), bytes)
        override fun delete(path: String) = check(path.isNotEmpty()).let { this@MemoryFolder.delete(full(path)) }
        override fun makeFolder(path: String) {
            val names = full(path).split('/')
            for (n in 1..names.size) this@MemoryFolder.makeFolder(names.take(n).joinToString("/"))
        }
        override fun deleteIfEmpty() {
            if (root.isNotEmpty() && list("")?.isEmpty() == true) this@MemoryFolder.delete(root)
        }
    }

    override fun replace(path: String, bytes: ByteArray) { files[path] = Stored(bytes, files.getValue(path).modified) }
    fun snapshot(): () -> Unit {
        val oldFiles = files.toMap()
        val oldFolders = folders.toSet()
        return { files.clear(); files.putAll(oldFiles); folders.clear(); folders.addAll(oldFolders) }
    }
}

class MemorySecrets(var secret: String? = null) : SecretStore {
    override fun load() = secret
    override fun save(secret: String?) { this.secret = secret }
}

/** A group of phones that share a server. */
internal class World(seed: Int = 1, private val limits: SyncEngine.Limits = SyncEngine.Limits()) {
    val random = Random(seed)
    var time = 1_800_000_000_000
    val folder = MemoryFolder { time }
    private var devices = 0
    private var texts = 0

    // Testing a password is made cheap: here it is not what is being tested.
    val crypto = AgeCrypto(workFactor = 2)

    /** Long, so that it cannot turn up by chance among encrypted bytes. */
    fun newDevice() = "device${++devices}"

    inner class Phone(val log: MemoryLog = MemoryLog(newDevice(), ::newDevice), var state: SyncState? = null) {
        var clockError = 0L
        val store = object : StateStore {
            override fun load() = state
            override fun save(state: SyncState?) { this@Phone.state = state }
        }

        val engine get() = SyncEngine(log, store, folder, crypto, { time + clockError }, limits)

        fun write(count: Int = 1): List<String> = List(count) { "t${++texts}".also(log::write) }
        fun sync() = engine.sync()

        /** The phone's backup, with everything it had. */
        fun clone() = Phone(log.copy(), state).also { it.clockError = clockError }
    }

    /** What the server knows about, by name. */
    fun names(kind: String) = folder.files.keys.filter { it.substringAfter('/').startsWith(kind) }
}
