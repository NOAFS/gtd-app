// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL
import gtd.core.Area
import gtd.core.Entity
import gtd.core.Project
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.log.Body
import gtd.core.log.Change
import gtd.core.log.ChangeLog
import gtd.core.log.EntityState
import gtd.core.log.Heads
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import gtd.core.log.Stamp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.random.Random

/**
 * Keeps the log of changes in SQLite and, in memory, what results from it. A write is on disk
 * before it appears in [snapshot].
 */
class Database(
    driver: SQLiteDriver,
    path: String,
    /** Milliseconds since 1970. */
    private val clock: () -> Long,
) : ChangeLog, AutoCloseable {
    private val lock = Any()
    private val db: SQLiteConnection = driver.open(path)
    private val states = HashMap<Pair<String, String>, EntityState>()
    private val heads = HashMap<String, Long>()
    private var lastTime = 0L

    override var device: String = ""
        private set

    @kotlin.concurrent.Volatile
    var snapshot = Snapshot()
        private set

    @kotlin.concurrent.Volatile
    private var listeners = emptyList<(Snapshot) -> Unit>()

    /** Calls [listener] after every change with the latest snapshot, on the thread that made it. */
    fun listen(listener: (Snapshot) -> Unit) = synchronized(lock) { listeners += listener }

    private val telling = Any()

    /** One at a time, so that nobody is left with an older snapshot than the last one. */
    private fun tellListeners() = synchronized(telling) { listeners.forEach { it(snapshot) } }

    init {
        db.execSQL("PRAGMA journal_mode = WAL")
        // What has been synchronised must not be lost in a power cut, so wait for the disk.
        db.execSQL("PRAGMA synchronous = FULL")
        val version = db.one("PRAGMA user_version") { it.getLong(0) }!!
        check(version <= VERSION) { "These data come from a newer version of the app" }
        if (version == 0L) transaction { create() }
        device = meta(DEVICE)!!
        load()
    }

    private fun create() {
        db.execSQL(
            """CREATE TABLE change (
                device TEXT NOT NULL, seq INTEGER NOT NULL, time INTEGER NOT NULL,
                kind TEXT NOT NULL, entity TEXT NOT NULL, day TEXT, body TEXT NOT NULL,
                PRIMARY KEY (device, seq)
            ) WITHOUT ROWID""",
        )
        db.execSQL("CREATE INDEX change_kind ON change (kind, day)")
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) WITHOUT ROWID")
        setMeta(DEVICE, newId())
        db.execSQL("PRAGMA user_version = $VERSION")
    }

    private fun load() {
        states.clear()
        heads.clear()
        val records = ArrayList<Record>()
        // One device at a time, so that its name is not read again for each of its changes.
        for (device in devices()) {
            db.prepare("SELECT seq, time, body FROM change WHERE device = ? ORDER BY seq").use {
                it.bindText(1, device)
                while (it.step()) {
                    val change = Change(device, it.getLong(0), it.getLong(1), read(it.getText(2)))
                    heads[device] = change.seq
                    lastTime = maxOf(lastTime, change.time)
                    when (val body = change.body) {
                        is Body.Add -> records += body.record
                        else -> state(body).apply(change)
                    }
                }
            }
        }
        snapshot = Snapshot().with(records).with(states.mapValues { (key, state) -> entity(key, state) }, placesOfDeleted(states.keys))
    }

    /** Looks for each one after the last, without going through all the changes. */
    private fun devices(): List<String> = db.prepare("SELECT min(device) FROM change WHERE device > ?").use {
        generateSequence("") { last ->
            it.reset()
            it.bindText(1, last)
            if (it.step() && !it.isNull(0)) it.getText(0) else null
        }.drop(1).toList()
    }

    fun now(): Long = clock()

    // Writing

    /** Saves everything [block] does together, or nothing. */
    fun write(block: Edit.() -> Unit) {
        synchronized(lock) {
            val edit = Edit(snapshot)
            edit.block()
            val changes = edit.changes()
            if (changes.isEmpty()) return
            transaction { insert(changes) }
            absorb(changes)
        }
        tellListeners()
    }

    /** Several changes that are saved together. */
    inner class Edit internal constructor(
        /** How everything was before this edit. */
        val before: Snapshot,
    ) {
        private val entities = LinkedHashMap<Pair<String, String>, Entity?>()
        private val origins = HashMap<Pair<String, String>, Entity>()
        private val records = ArrayList<Record>()

        /** Creates [entity] or saves only what is different in it. */
        fun put(entity: Entity) {
            entities[Kinds.of(entity).name to entity.id] = entity
        }

        /**
         * Saves only what goes from [from] to [entity], and leaves the rest as it is now, even if
         * another phone has changed it in the meantime.
         */
        fun put(entity: Entity, from: Entity) {
            put(entity)
            origins[Kinds.of(entity).name to entity.id] = from
        }

        fun delete(entity: Entity) {
            entities[Kinds.of(entity).name to entity.id] = null
        }

        fun add(record: Record) {
            records += record
        }

        internal fun changes(): List<Change> {
            val changes = ArrayList<Change>()
            var time = lastTime
            fun add(body: (time: Long, seen: Long) -> Body) {
                time = maxOf(clock(), time + 1)
                val seen = (heads[device] ?: 0) + changes.size
                changes += Change(device, seen + 1, time, body(time, seen))
            }
            for ((key, entity) in entities) {
                if (entity == null) {
                    add { _, seen -> Body.Delete(key.first, key.second, heads + (device to seen)) }
                } else {
                    val state = states[key]
                    for ((field, value) in fields(entity, origins[key], isKnown = state != null)) {
                        add { _, _ -> Body.Set(key.first, key.second, field, value, state?.heads(field).orEmpty()) }
                    }
                }
            }
            for (record in records) add { now, _ -> Body.Add(record.copy(sequence = now)) }
            return changes
        }

        @Suppress("UNCHECKED_CAST")
        private fun <T : Entity> fields(entity: T, from: Entity?, isKnown: Boolean): Map<String, JsonElement> {
            val kind = Kinds.of(entity)
            val old = before.all(kind)[entity.id]
            // Something deleted keeps its old fields, so to bring it back they all have to be said.
            return if (old == null && isKnown) kind.fields.of(entity) else kind.fields.difference(if (old != null && from != null) from as T else old, entity)
        }
    }

    // Reading and joining

    /** Updates the memory with changes that are already on disk. */
    private fun absorb(changes: List<Change>) {
        val touched = LinkedHashSet<Pair<String, String>>()
        val records = ArrayList<Record>()
        for (change in changes) {
            heads[change.device] = change.seq
            lastTime = maxOf(lastTime, change.time)
            when (val body = change.body) {
                is Body.Add -> records += body.record
                else -> {
                    state(body).apply(change)
                    touched += keyOf(body)
                }
            }
        }
        snapshot = snapshot.with(records).with(touched.associateWith { entity(it, states.getValue(it)) }, placesOfDeleted(touched))
    }

    private fun keyOf(body: Body) = when (body) {
        is Body.Set -> body.kind to body.id
        is Body.Delete -> body.kind to body.id
        is Body.Add -> RECORD to body.record.actionId
    }

    private fun state(body: Body) = states.getOrPut(keyOf(body)) { EntityState() }

    private fun entity(key: Pair<String, String>, state: EntityState): Entity? {
        if (state.isDeleted) return null
        return read(key, state)
    }

    /** What was inside keeps being as private as the places above the deleted one. */
    private fun placesOfDeleted(keys: Collection<Pair<String, String>>): Map<String, String> = buildMap {
        for (key in keys) {
            if (key.first != Kinds.AREA.name && key.first != Kinds.PROJECT.name) continue
            val state = states.getValue(key)
            if (!state.isDeleted) continue
            val above = when (val place = read(key, state)) {
                is Area -> place.parent
                is Project -> place.place
                else -> null
            }
            if (above != null) put(key.second, above)
        }
    }

    private fun read(key: Pair<String, String>, state: EntityState): Entity? {
        val kind = Kinds.named(key.first) ?: return null
        // Another phone may have sent only part of it so far, for example its note without its name.
        return runCatching { kind.fields.entity(key.second, state.fields()) }.getOrNull()
    }

    private fun insert(changes: List<Change>) {
        db.prepare("INSERT INTO change (device, seq, time, kind, entity, day, body) VALUES (?, ?, ?, ?, ?, ?, ?)").use {
            for (change in changes) {
                val (kind, id) = keyOf(change.body)
                val day = (change.body as? Body.Add)?.record?.day?.toString()
                it.bindText(1, change.device)
                it.bindLong(2, change.seq)
                it.bindLong(3, change.time)
                it.bindText(4, kind)
                it.bindText(5, id)
                if (day == null) it.bindNull(6) else it.bindText(6, day)
                it.bindText(7, json.encodeToString(Body.serializer(), change.body))
                it.step()
                it.reset()
            }
        }
    }

    /** What was deleted lately, as it was, the latest first. Saving it again brings it back. */
    fun deletedInLastDays(days: Int): List<Entity> = synchronized(lock) {
        val time = clock() - days * 86_400_000L
        states.entries.mapNotNull { (key, state) -> state.deletedAt?.takeIf { it > time }?.let { Triple(key, state, it) } }
            .sortedByDescending { it.third }.mapNotNull { (key, state, _) -> read(key, state) }
    }

    // What synchronisation uses

    override fun heads(): Heads = synchronized(lock) { heads.toMap() }

    override fun changes(device: String, afterSeq: Long, limit: Int): List<Change> = synchronized(lock) {
        db.prepare(
            "SELECT device, seq, time, body FROM change WHERE device = ? AND seq > ? ORDER BY seq LIMIT ?",
        ).use {
            it.bindText(1, device)
            it.bindLong(2, afterSeq)
            it.bindLong(3, limit.toLong())
            buildList { while (it.step()) add(it.change()) }
        }
    }

    override fun receive(changes: List<Change>) {
        synchronized(lock) {
            val next = HashMap(heads)
            val new = changes.filter { change ->
                val known = next[change.device] ?: 0
                if (change.seq <= known) return@filter false
                require(change.device != device) { "Changes of this device that it did not make" }
                require(change.seq == known + 1) { "Changes missing before ${change.device} ${change.seq}" }
                next[change.device] = change.seq
                true
            }
            if (new.isEmpty()) return
            transaction { insert(new) }
            absorb(new)
        }
        tellListeners()
    }

    override fun renewDevice(keep: Long) {
        synchronized(lock) {
            val old = device
            val new = newId()
            val later = changes(old, keep, Int.MAX_VALUE)
            val moved = later.mapTo(HashSet()) { it.stamp }
            fun Stamp.renewed() = if (this in moved) copy(device = new) else this
            val renewed = later.map { change ->
                val body = when (val body = change.body) {
                    is Body.Set -> body.copy(replaces = body.replaces.map { it.renewed() })
                    is Body.Delete -> {
                        val seen = body.seen[old] ?: 0
                        body.copy(
                            seen = if (seen <= keep) body.seen else body.seen + (old to keep) + (new to seen - keep),
                        )
                    }
                    is Body.Add -> body
                }
                Change(new, change.seq - keep, change.time, body)
            }
            transaction {
                db.prepare("DELETE FROM change WHERE device = ? AND seq > ?").use {
                    it.bindText(1, old)
                    it.bindLong(2, keep)
                    it.step()
                }
                insert(renewed)
                setMeta(DEVICE, new)
            }
            device = new
            load()
        }
        tellListeners()
    }

    // Values that belong to this phone only and are not synchronised

    fun local(key: String): String? = synchronized(lock) { meta("local.$key") }

    fun setLocal(key: String, value: String?) = synchronized(lock) {
        if (value != null) {
            setMeta("local.$key", value)
        } else {
            db.prepare("DELETE FROM meta WHERE key = ?").use {
                it.bindText(1, "local.$key")
                it.step()
            }
            Unit
        }
    }

    /** Writes a compact copy of everything to a new file. */
    fun copyTo(path: String) = synchronized(lock) {
        db.prepare("VACUUM INTO ?").use {
            it.bindText(1, path)
            it.step()
        }
        Unit
    }

    override fun close() = synchronized(lock) { db.close() }

    private fun meta(key: String) = db.prepare("SELECT value FROM meta WHERE key = ?").use {
        it.bindText(1, key)
        if (it.step()) it.getText(0) else null
    }

    private fun setMeta(key: String, value: String) {
        db.prepare("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)").use {
            it.bindText(1, key)
            it.bindText(2, value)
            it.step()
        }
    }

    private inline fun transaction(block: () -> Unit) {
        db.execSQL("BEGIN IMMEDIATE")
        try {
            block()
            db.execSQL("COMMIT")
        } catch (e: Throwable) {
            try {
                db.execSQL("ROLLBACK")
            } catch (second: Throwable) {
                e.addSuppressed(second)
            }
            throw e
        }
    }

    private fun SQLiteStatement.change() =
        Change(getText(0), getLong(1), getLong(2), read(getText(3)))

    /**
     * The same as reading it with [Body.serializer], which takes several times longer to find out
     * which kind it is. Opening the app reads all there is, so it shows. What does not look as this
     * app writes it goes the long way.
     */
    private fun read(body: String): Body {
        try {
            if (body.startsWith(ADD) && body.endsWith("}")) return Body.Add(json.decodeFromString(Record.serializer(), body.substring(ADD.length, body.length - 1)))
            if (body.startsWith(SET)) return json.decodeFromString(Body.Set.serializer(), "{" + body.substring(SET.length))
        } catch (_: IllegalArgumentException) {
            // The long way says what is wrong with it.
        }
        return json.decodeFromString(Body.serializer(), body)
    }

    private inline fun <T> SQLiteConnection.one(sql: String, read: (SQLiteStatement) -> T): T? =
        prepare(sql).use { if (it.step()) read(it) else null }

    companion object {
        private const val VERSION = 1L
        private const val DEVICE = "device"
        private const val RECORD = "record"

        private const val ADD = """{"type":"record","record":"""
        private const val SET = """{"type":"set","""

        // Strict on purpose: a change that is not fully understood must not be stored half read.
        private val json = Json

        fun newId() = Random.nextLong().toULong().toString(36) + Random.nextLong().toULong().toString(36)
    }
}
