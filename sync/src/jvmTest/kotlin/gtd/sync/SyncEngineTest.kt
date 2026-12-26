// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "caballo correcto pila grapa"
private const val DAY = 24 * 60 * 60 * 1000L

class SyncEngineTest {
    private val small = SyncEngine.Limits(changesPerFile = 3, filesPerFull = 3)

    private fun World.connected(): World.Phone = Phone().also { assertNull(it.engine.create(PASSWORD).problem) }
    private fun World.joined(): World.Phone = Phone().also { assertNull(it.engine.join(PASSWORD).problem) }

    private fun problemOf(work: () -> Unit) = assertFailsWith<SyncException> { work() }.problem

    @Test
    fun `two phones end up with the same`() {
        val world = World()
        val a = world.connected()
        a.write(5)
        a.sync()
        val b = world.Phone()
        b.write(2)
        assertEquals(SyncResult(received = 5, sent = 2), b.engine.join(PASSWORD))
        assertEquals(SyncResult(received = 2, sent = 0), a.sync())
        assertEquals(a.log.all, b.log.all)
        assertEquals(SyncResult(0, 0), a.sync())
    }

    @Test
    fun `a reinstalled phone recovers everything with the password`() {
        val world = World(limits = small)
        val old = world.connected()
        repeat(20) {
            old.write(4)
            old.sync()
        }
        assertEquals(old.log.all, world.joined().log.all)
    }

    @Test
    fun `a wrong password changes nothing`() {
        val world = World()
        world.connected().apply { write(); sync() }
        val phone = world.Phone()
        phone.write()
        assertEquals(Problem.WrongPassword, problemOf { phone.engine.join("otra") })
        assertNull(phone.state)
        assertEquals(1, phone.log.texts().size)
        assertEquals(Problem.AlreadyCreated, problemOf { phone.engine.create("otra") })
    }

    @Test
    fun `creating the folder can be repeated if it was cut off`() {
        for (cut in 0..14) {
            val world = World()
            val phone = world.Phone()
            phone.write(3)
            world.folder.failAfter = cut
            runCatching { phone.engine.create(PASSWORD) }
            world.folder.failAfter = Int.MAX_VALUE
            assertNull(phone.engine.create(PASSWORD).problem, "cut $cut")
            assertEquals(3, world.joined().log.texts().size, "cut $cut")
        }
    }

    @Test
    fun `nothing readable reaches the server`() {
        val world = World()
        val phone = world.connected()
        phone.log.write("secreto-muy-visible")
        phone.sync()
        val key = phone.state!!.key
        for ((name, file) in world.folder.files) {
            val text = file.bytes.toString(Charsets.ISO_8859_1)
            assertTrue(text.startsWith("age-encryption.org/v1\n"), name)
            assertFalse("secreto" in text || "action" in text || key in text || phone.log.device in text)
        }
    }

    @Test
    fun `cutting it off at any call loses nothing and repeats nothing`() {
        for (cut in 0..60) {
            val world = World(limits = small)
            val a = world.connected()
            val b = world.joined()
            repeat(3) {
                a.write(4)
                b.write(1)
                world.folder.failAfter = cut
                runCatching { a.sync() }.onFailure { assertTrue(it is SyncException) }
                world.folder.failAfter = Int.MAX_VALUE
                b.sync()
            }
            a.sync(); b.sync(); a.sync()
            assertEquals(15, a.log.texts().size, "cut $cut")
            assertEquals(a.log.all, b.log.all, "cut $cut")
            assertEquals(2, a.log.all.size, "no phone was taken for another")
        }
    }

    @Test
    fun `old files are tidied up`() {
        val world = World(limits = small)
        val phone = world.connected()
        repeat(200) {
            phone.write()
            phone.sync()
        }
        assertEquals(2, world.names("f-").size)
        assertTrue(world.names("c-").size <= 2 * small.filesPerFull, "${world.names("c-")}")
        assertEquals(phone.log.all, world.joined().log.all)
    }

    @Test
    fun `a phone that was away reads the full copy`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        repeat(50) { a.write(); a.sync() }
        assertNull(b.sync().problem)
        assertEquals(a.log.all, b.log.all)
        // And from then on it only reads what is new.
        a.write(); a.sync()
        val before = world.folder.downloaded
        b.sync()
        val new = world.folder.files.filterKeys { "/c-" in it }.maxBy { it.key }.value
        assertEquals(new.bytes.size.toLong(), world.folder.downloaded - before)
    }

    // ---- Damage -----------------------------------------------------------------------------

    @Test
    fun `any single damaged file is noticed and repaired by its owner`() {
        for (damage in listOf<(ByteArray) -> ByteArray>(
            { it.copyOf(it.size / 2) },
            { ByteArray(0) },
            { it.copyOf().also { b -> b[b.size - 5] = (b[b.size - 5] + 1).toByte() } },
            { it.copyOf().also { b -> b[30] = (b[30] + 1).toByte() } },
            { "<html>Error</html>".toByteArray() },
        )) {
            val world = World(limits = small)
            val a = world.connected()
            repeat(9) { a.write(); a.sync() }
            for (path in world.folder.files.keys.toList()) {
                // It may have been tidied up in the meantime.
                val good = world.folder.files[path]?.bytes ?: continue
                world.folder.replace(path, damage(good))
                world.time += 8 * DAY
                assertNull(a.sync().problem)
                val new = world.joined()
                assertEquals(a.log.all.getValue(a.log.device), new.log.all.getValue(a.log.device), path)
            }
        }
    }

    @Test
    fun `with the only phone lost, one damaged full copy is not a loss`() {
        val world = World(limits = small)
        val a = world.connected()
        repeat(20) { a.write(); a.sync() }
        val newest = (world.names("f-") + world.names("r-")).maxBy { it }
        world.folder.replace(newest, ByteArray(10))
        val new = world.Phone()
        assertNull(new.engine.join(PASSWORD).problem)
        assertEquals(a.log.texts(), new.log.texts())
    }

    @Test
    fun `what cannot be recovered is said, and the rest arrives`() {
        val world = World(limits = SyncEngine.Limits(filesPerFull = 100))
        val a = world.connected()
        repeat(5) { a.write(); a.sync() }
        val third = world.names("c-").sorted()[2]
        world.folder.replace(third, ByteArray(10))
        val b = world.Phone()
        assertEquals(Problem.Damaged(1), b.engine.join(PASSWORD).problem)
        assertEquals(3, b.log.texts().size)
        // The first phone sees that its file is not the one it uploaded.
        a.sync()
        assertNull(b.sync().problem)
        assertEquals(a.log.texts(), b.log.texts())
    }

    @Test
    fun `files changed around by the server are not accepted`() {
        val world = World(limits = SyncEngine.Limits(filesPerFull = 100))
        val a = world.connected()
        repeat(4) { a.write(); a.sync() }
        val (first, second) = world.names("c-").sorted()
        val one = world.folder.files.getValue(first).bytes
        world.folder.replace(first, world.folder.files.getValue(second).bytes)
        world.folder.replace(second, one)
        val b = world.Phone()
        assertTrue(b.engine.join(PASSWORD).problem is Problem.Damaged)
        assertTrue(b.log.texts().all { it in a.log.texts() })
    }

    @Test
    fun `it does not complain forever about what was lost with a phone`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        val lost = world.joined()
        lost.write(); lost.sync(); a.sync(); a.write(); a.sync()
        // Only the header of a's changes is left to say that the lost phone wrote something.
        world.folder.files.keys.filter { "-${lost.log.device}-" in it || "/r-" in it || "/f-" in it }
            .forEach(world.folder.files::remove)
        assertEquals(Problem.MissingChanges, b.sync().problem)
        world.time += 8 * DAY
        b.sync()
        assertNull(b.sync().problem)
    }

    @Test
    fun `an emptied or restored folder is filled again`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        a.write(3); a.sync(); b.sync()
        val old = world.folder.snapshot()
        a.write(20); a.sync(); b.write(10); b.sync(); a.sync()
        old()
        a.sync(); b.sync()
        assertEquals(33, world.joined().log.texts().size)
        world.folder.delete(a.state!!.epoch)
        // It is enough that one of them comes back.
        a.sync()
        assertEquals(33, world.joined().log.texts().size)
        assertNull(b.sync().problem)
    }

    // ---- Clocks and versions ----------------------------------------------------------------

    @Test
    fun `clocks years apart do not matter`() {
        val world = World(limits = small)
        val a = world.connected().apply { clockError = 3650 * DAY }
        val b = world.joined().apply { clockError = -3650 * DAY }
        repeat(20) {
            a.write(); a.sync(); b.write(); b.sync()
            world.time += DAY
        }
        a.clockError = 0
        a.write(); a.sync(); b.sync(); a.sync()
        assertEquals(a.log.all, b.log.all)
        assertEquals(41, a.log.texts().size)
    }

    @Test
    fun `an older version stops at what it does not understand and goes on after updating`() {
        val world = World()
        val a = world.connected()
        val b = world.joined()
        a.write(2)
        a.sync()
        val state = a.state!!
        val device = a.log.device
        val name = DataFile.changesName(device, 3, 4, "aaaaaa")
        val header = """{"format":1,"epoch":"${state.epoch}","name":"$name","heads":{"$device":4},"extra":1}"""
        val lines = sequenceOf(
            header,
            """{"device":"$device","seq":3,"time":3,"body":{"type":"set","kind":"action","id":"x","field":"name","value":"x"}}""",
            """{"device":"$device","seq":4,"time":4,"body":{"type":"from-the-future","what":1}}""",
        )
        world.folder.create("${state.epoch}/$name", world.crypto.seal(state.key, lines))
        b.write()
        assertEquals(SyncResult(received = 3, sent = 1, Problem.UpdateNeeded), b.sync())
        assertEquals(Problem.UpdateNeeded, b.sync().problem)
        assertEquals(3, b.log.heads()[device])
        // An unknown field is not dropped in silence either.
        assertNull(FileFormat(world.crypto).parse(
            sequenceOf(header, """{"device":"d","seq":1,"time":1,"new":1,"body":{"type":"delete","kind":"a","id":"b","seen":{}}}"""),
            state.epoch, name,
        ).second.single().change)
    }

    // ---- Repeated devices -------------------------------------------------------------------

    @Test
    fun `a restored backup goes on as another device`() {
        val world = World(limits = small)
        val phone = world.connected()
        phone.write(5); phone.sync()
        val backup = phone.clone()
        phone.write(7); phone.sync()
        val other = world.joined()
        backup.write(2)
        assertNull(backup.sync().problem)
        assertNotEquals(phone.log.device, backup.log.device)
        assertEquals(14, backup.log.texts().size)
        phone.sync(); other.sync()
        assertEquals(backup.log.all, other.log.all)
        assertEquals(backup.log.all, phone.log.all)
    }

    @Test
    fun `two clones used at the same time lose nothing`() {
        val world = World(limits = small)
        val one = world.connected()
        one.write(3); one.sync()
        val two = one.clone()
        repeat(10) { one.write(); two.write(); one.sync(); two.sync() }
        one.sync(); two.sync(); one.sync()
        assertEquals(23, one.log.texts().size)
        assertEquals(one.log.all, two.log.all)
    }

    @Test
    fun `an old copy of the database gets back what it lacks of the others`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        a.write(); a.sync(); b.sync()
        val old = b.log.copy()
        // A full copy brings it all, and the change files disappear.
        repeat(12) { a.write(); a.sync() }
        b.sync()
        old.renewDevice(0)
        val restored = world.Phone(old, b.state)
        assertNull(restored.sync().problem)
        assertEquals(a.log.all, restored.log.all)
    }

    @Test
    fun `losing the key but not the data is solved with the password`() {
        val world = World(limits = small)
        val phone = world.connected()
        phone.write(9); phone.sync()
        phone.write(2)
        phone.state = null
        assertNull(phone.engine.join(PASSWORD).problem)
        assertEquals(11, phone.log.texts().size)
        assertEquals(phone.log.all, world.joined().log.all)
    }

    @Test
    fun `files of old installations are deleted once copied`() {
        val world = World(limits = small)
        var phone = world.connected()
        repeat(5) {
            phone.write(4); phone.sync()
            world.time += 100 * DAY
            phone = world.joined()
            phone.write(); phone.sync()
        }
        world.time += DAY
        phone.sync()
        assertTrue(world.names("").none { name -> (1..5).any { "-d$it-" in name } }, "${world.names("")}")
        assertEquals(25, world.joined().log.texts().size)
    }

    @Test
    fun `a phone that comes back after being given up on loses nothing`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        b.write(3); b.sync(); a.sync()
        b.write(2)
        repeat(10) { world.time += 30 * DAY; a.write(); a.sync() }
        assertTrue(world.names("").none { "-${b.log.device}-" in it })
        assertNull(b.sync().problem)
        assertNull(a.sync().problem)
        assertEquals(15, a.log.texts().size)
        assertEquals(a.log.all, b.log.all)
    }

    // ---- Password ---------------------------------------------------------------------------

    @Test
    fun `changing the password leaves out whoever had the old one`() {
        val world = World(limits = small)
        val a = world.connected()
        val b = world.joined()
        a.write(5); a.sync(); b.sync()
        b.write(2)
        val oldKey = a.state!!.key
        val oldEpoch = a.state!!.epoch
        assertNull(a.engine.changePassword("una clave nueva y larga").problem)
        assertTrue(world.folder.files.keys.none { it.startsWith(oldEpoch) })
        a.write(); a.sync()

        assertEquals(Problem.PasswordChanged, problemOf { b.sync() })
        assertEquals(Problem.WrongPassword, problemOf { b.engine.join(PASSWORD) })
        for ((path, file) in world.folder.files) {
            assertFailsWith<DamagedFileException>(path) { world.crypto.open(oldKey, file.bytes) }
        }
        assertNull(b.engine.join("una clave nueva y larga").problem)
        a.sync()
        assertEquals(8, a.log.texts().size)
        assertEquals(a.log.all, b.log.all)
    }

    @Test
    fun `a password change cut off at any call ends in one of the two`() {
        for (cut in 0..25) {
            val world = World(limits = small)
            val a = world.connected()
            val b = world.joined()
            a.write(5); a.sync()
            b.write(3); b.sync()
            world.folder.failAfter = cut
            val done = runCatching { a.engine.changePassword("nueva") }.isSuccess
            world.folder.failAfter = Int.MAX_VALUE
            a.write()
            assertNull(a.sync().problem, "cut $cut")
            assertEquals(1, world.folder.files.keys.map { it.substringBefore('/') }.toSet().size, "cut $cut")
            val new = world.Phone()
            val works = listOf(PASSWORD, "nueva").filter { runCatching { new.engine.join(it) }.isSuccess }
            assertEquals(1, works.size, "cut $cut")
            if (done) assertEquals("nueva", works.single())
            assertEquals(9, new.log.texts().size, "cut $cut")
        }
    }

    // ---- Copy in a file ---------------------------------------------------------------------

    @Test
    fun `a copy in a file restores everything and gets to the folder`() {
        val world = World(limits = small)
        val a = world.connected()
        a.write(700); a.sync()
        val copy = a.engine.writeCopy("clave de la copia")
        val other = World(seed = 2)
        val b = other.Phone(MemoryLog("x1") { "x2" })
        assertEquals(Problem.WrongPassword, problemOf { b.engine.readCopy("mala", copy) })
        assertEquals(Problem.Damaged(1), problemOf { b.engine.readCopy("clave de la copia", copy.copyOf(copy.size - 40)) })
        assertEquals(700, b.engine.readCopy("clave de la copia", copy))
        assertEquals(0, b.engine.readCopy("clave de la copia", copy))
        b.engine.create(PASSWORD)
        assertEquals(700, other.Phone().also { it.engine.join(PASSWORD) }.log.texts().size)
    }

    @Test
    fun `twenty years of use fit in a phone`() {
        val world = World()
        val a = world.connected()
        // Some fifteen marks a day.
        repeat(110_000) { a.log.write("record-$it-${world.random.nextLong()}") }
        a.sync()
        val full = world.names("f-").sumOf { world.folder.files.getValue(it).bytes.size }
        assertTrue(full < 6_000_000, "$full bytes")
        assertEquals(110_000, world.joined().log.heads()[a.log.device])
    }

    // ---- Everything at once -----------------------------------------------------------------

    @Test
    fun `thousands of random events lose nothing`() {
        val lives = System.getProperty("lives")?.toInt() ?: 60
        (0 until lives).toList().parallelStream().forEach { seed -> randomLife(seed) }
    }

    private fun randomLife(seed: Int) {
        val world = World(seed, small)
        val random = world.random
        // Half of the time files are lost, and the other half there are clones that go unnoticed.
        // Both at once is the only thing the folder alone cannot sort out.
        val honest = seed % 2 == 0
        val phones = mutableListOf(world.connected(), world.joined(), world.joined())
        val written = HashSet<String>()
        // Two phones can change it at the same time, and then only one of the two is valid.
        val passwords = mutableListOf(PASSWORD)
        var backup = world.folder.snapshot()
        val clones = ArrayList<World.Phone>()

        fun World.Phone.trySync() {
            try {
                sync()
            } catch (e: SyncException) {
                if (e.problem == Problem.PasswordChanged) passwords.reversed().any { runCatching { engine.join(it) }.isSuccess }
            }
        }

        repeat(150) {
            world.folder.failures = random
            val phone = phones.random(random)
            world.time += random.nextLong(DAY)
            when (random.nextInt(40)) {
                in 0..12 -> written += phone.write(random.nextInt(1, 8))
                in 13..30 -> phone.trySync()
                31 -> phone.clockError = random.nextLong(-1000 * DAY, 1000 * DAY)
                32, 33 -> world.folder.files.keys.filter { "/key" !in it }.randomOrNull(random)?.let {
                    world.folder.replace(it, random.nextBytes(random.nextInt(300)))
                }
                34 -> if (honest) Unit else world.folder.files.keys.randomOrNull(random)?.let(world.folder.files::remove)
                35 -> backup = world.folder.snapshot()
                36 -> if (!honest && random.nextInt(3) == 0 && passwords.size == 1) backup()
                37 -> clones += phone.clone()
                38 -> clones.removeLastOrNull()?.let {
                    // The app notices when the system restores its backup, but not other tools.
                    if (!honest) it.log.renewDevice(it.log.heads()[it.log.device] ?: 0)
                    phones += it
                }
                39 -> if (random.nextInt(4) == 0) {
                    val new = passwords.last() + "+"
                    // Whether it worked or was cut off is known on the next synchronisation.
                    world.folder.failures = null
                    val before = phone.state!!.epoch
                    runCatching { phone.engine.changePassword(new) }
                    if (phone.state!!.epoch != before) passwords += new
                }
            }
        }
        world.folder.failures = null
        repeat(4) {
            world.time += 8 * DAY
            phones.forEach { it.trySync() }
        }
        val first = phones.first().log
        if (System.getProperty("explain") != null) phones.forEach {
            println("EXPL $seed ${it.log.device} ${runCatching { it.sync() }} ${it.log.heads()} known=${it.state?.known} epoch=${it.state?.epoch} lacks=${written - it.log.texts().toSet()}")
        }.also { println("EXPL " + world.folder.files.map { (n, f) -> "$n:${f.bytes.size}" }) }
        assertTrue(first.texts().containsAll(written), "seed $seed: lost ${written - first.texts().toSet()}")
        phones.forEach { assertEquals(first.all, it.log.all, "seed $seed") }
        val new = world.Phone()
        val joined = passwords.firstNotNullOf { runCatching { new.engine.join(it) }.getOrNull() }
        // A phone that became another device leaves its old files with no one to repair them, so
        // it may say that one is damaged. What it brought has to be there all the same.
        assertTrue(joined.problem == null || joined.problem is Problem.Damaged, "seed $seed: $joined")
        assertEquals(first.all, new.log.all, "seed $seed")
    }
}
