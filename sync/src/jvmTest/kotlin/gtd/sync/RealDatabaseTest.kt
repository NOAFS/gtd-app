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

    /** Everything a person could notice. */
    private fun Snapshot.contents() =
        Kinds.all.associate { it.name to all(it).toSortedMap().toMap() } to records.all.sortedBy { it.id }.toList()

    private fun Phone.use(random: Random) = db.write {
        val id = "a${random.nextInt(8)}"
        val action = db.snapshot.actions[id]
        when (random.nextInt(6)) {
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
                    else -> runCatching { phone.engine.sync() }.onFailure { assertTrue(it is SyncException, "$it") }
                }
            }
            world.folder.failures = null
            repeat(2) { phones.forEach { assertNull(it.engine.sync().problem) } }
            val expected = phones[0].db.snapshot.contents()
            phones.forEach { assertEquals(expected, it.db.snapshot.contents(), "seed $seed") }
            val new = Phone(world)
            assertNull(new.engine.join("clave").problem)
            assertEquals(expected, new.db.snapshot.contents(), "seed $seed")
        }
    }
}
