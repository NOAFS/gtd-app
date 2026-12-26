// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import gtd.data.Database
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** The real database and its merge rules, through the encrypted folder and with a bad connection. */
class RealDatabaseTest {
    private val files: File = Files.createTempDirectory("gtd-sync").toFile()
    private val open = ArrayList<Database>()
    private val today = LocalDate(2026, 3, 2)

    @AfterTest
    fun clean() {
        open.forEach { it.close() }
        files.deleteRecursively()
    }

    private inner class Phone(val world: World, path: String = File(files, "${open.size}").path) {
        var clockError = 0L
        val db = Database(BundledSQLiteDriver(), path) { world.time++ + clockError }.also { open += it }
        var state: SyncState? = null
        val engine
            get() = SyncEngine(
                db,
                object : StateStore {
                    override fun load() = state
                    override fun save(state: SyncState?) { this@Phone.state = state }
                },
                world.folder, world.crypto, { world.time + clockError },
                SyncEngine.Limits(changesPerFile = 5, filesPerFull = 4),
            )
    }

    /** What there is in the folder, for whoever has the key. */
    private fun Phone.opened() = world.folder.files.filterKeys { !it.endsWith("key.age") }
        .map { (_, file) -> world.crypto.open(state!!.key, file.bytes).joinToString("\n") }

    /** Everything a person could notice. */
    private fun Snapshot.contents() =
        Kinds.all.associate { it.name to all(it).toSortedMap().toMap() } to records.all.sortedBy { it.id }.toList()

    private fun Phone.use(random: Random) = db.write {
        val id = "a${random.nextInt(8)}"
        val action = db.snapshot.actions[id]
        when (random.nextInt(7)) {
            6 -> db.deletedInLastDays(30).randomOrNull(random)?.let(::erase)
            0 -> action?.let(::delete)
            1 -> action?.let { put(it.copy(name = "n${random.nextInt(99)}")) }
            2 -> action?.let { put(it.copy(minutes = random.nextInt(99))) }
            3 -> put(Area(id = "area${random.nextInt(3)}", name = "z${random.nextInt(99)}"))
            4 -> add(Record(id = "r${random.nextLong()}", actionId = id, type = RecordType.DONE, day = today, sequence = db.now()))
            else -> if (action == null) put(Action(id = id, name = "nueva", created = today))
        }
    }

    @Test
    fun `phones with the real database always end up the same`() {
        repeat(8) { seed ->
            val world = World(seed)
            val random = world.random
            val phones = MutableList(3) { Phone(world) }
            phones[0].engine.create("clave")
            phones.drop(1).forEach { it.engine.join("clave") }
            repeat(200) { step ->
                world.folder.failures = random
                val phone = phones.random(random)
                when (random.nextInt(20)) {
                    in 0..11 -> phone.use(random)
                    12 -> phone.clockError = random.nextLong(-1_000_000_000, 1_000_000_000)
                    13 -> if (step % 5 == 0) {
                        // Its backup is restored on another phone, as the app does it.
                        val copy = File(files, "copy-$seed-$step").path
                        phone.db.copyTo(copy)
                        phones += Phone(world, copy).also {
                            it.db.renewDevice(it.db.heads()[it.db.device] ?: 0)
                            it.state = phone.state
                        }
                    }
                    14 -> phone.db.eraseOld(0)
                    else -> runCatching { phone.engine.sync() }.onFailure { assertTrue(it is SyncException, "$it") }
                }
            }
            world.folder.failures = null
            repeat(2) { phones.forEach { assertNull(it.engine.sync().problem) } }
            // What was erased while they agreed goes through once more.
            phones.forEach { it.db.eraseOld(0) }
            repeat(3) { phones.forEach { assertNull(it.engine.sync().problem) } }
            val expected = phones[0].db.snapshot.contents()
            phones.forEach { assertEquals(expected, it.db.snapshot.contents(), "seed $seed") }
            val new = Phone(world)
            assertNull(new.engine.join("clave").problem)
            assertEquals(expected, new.db.snapshot.contents(), "seed $seed")
        }
    }

    @Test
    fun `what is erased leaves the server`() {
        for (isByHand in listOf(true, false)) {
            val world = World()
            val a = Phone(world)
            val b = Phone(world)
            a.engine.create("clave")
            b.engine.join("clave")
            val action = Action(id = "x", name = "SecretName", created = today)
            a.db.write { put(action) }
            repeat(12) { i ->
                a.db.write { put(Action(id = "a$i", name = "other", created = today)) }
                a.engine.sync()
                b.db.write { put(Action(id = "b$i", name = "other", created = today)) }
                b.engine.sync()
            }
            assertTrue(a.opened().any { "SecretName" in it })
            a.db.write { delete(action) }
            a.engine.sync()
            b.engine.sync()
            if (isByHand) a.db.write { erase(action) } else {
                world.time += 31 * 86_400_000L
                a.db.eraseOld(30)
                b.db.eraseOld(30)
            }
            repeat(2) {
                assertNull(a.engine.sync().problem)
                assertNull(b.engine.sync().problem)
            }
            assertTrue(a.opened().none { "SecretName" in it }, "by hand: $isByHand")
            val calls = world.folder.files.keys.toSet()
            a.engine.sync()
            assertEquals(calls, world.folder.files.keys.toSet())
            val new = Phone(world)
            assertNull(new.engine.join("clave").problem)
            assertEquals(a.db.snapshot.contents(), new.db.snapshot.contents())
        }
    }
}
