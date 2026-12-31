// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import gtd.core.Edition
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "una clave de prueba"
private const val DAY = 24 * 60 * 60 * 1000L

/** Taking the data to another folder, with several phones. */
class MoveTest {
    private val world = World()
    private val server = world.folder
    private val account = Account("https://nube.example.org/remote.php/dav/files/ana/", "ana", "secreta", "Urdimbre")
    private var texts = 0

    private inner class Phone(val account: Account = this@MoveTest.account) {
        val log = MemoryLog(world.newDevice(), world::newDevice)
        val secrets = MemorySecrets()

        /** As after starting the app. */
        val sync get() = Sync(log, secrets, world.crypto, { server.at(whole(it)) }, { world.time })
        val folder get() = sync.status.account?.folder

        fun write(count: Int = 1) = repeat(count) { log.write("t${++texts}") }
        fun create() = apply { assertNull(sync.create(account, PASSWORD).problem) }
        fun join(at: Account = account) = apply { assertNull(sync.join(at, PASSWORD).problem) }
    }

    /** From the root of ana, which is where the paths of these tests begin. */
    private fun whole(account: Account) = account.path().joinToString("/").removePrefix("remote.php/dav/files/ana").trim('/')

    private fun filesIn(folder: String) = server.files.keys.filter { it.startsWith("$folder/") }
    private fun problems(vararg phones: Phone) = phones.map { it.sync.sync().problem }

    @Test
    fun aSinglePhoneTakesEverythingAndLeavesNothingBehind() {
        val phone = Phone().apply { write(5); create(); write(2) }
        assertNull(phone.sync.moveTo("/Datos/Mis cosas/Urdimbre/").problem)
        assertEquals("Datos/Mis cosas/Urdimbre", phone.folder)
        assertNull(phone.sync.status.oldFolder)
        assertEquals(emptyList(), filesIn("Urdimbre"))
        assertNull(server.list("Urdimbre"))
        phone.write()
        assertNull(phone.sync.sync().problem)
        val other = Phone(account.copy(folder = "Datos/Mis cosas/Urdimbre")).join()
        assertEquals(phone.log.all, other.log.all)
        assertEquals(8, other.log.texts().size)
        assertEquals(2, other.log.all.size + if (other.log.device in other.log.all) 0 else 1, "no phone was taken for another")
    }

    @Test
    fun theOthersFollowAndThenTheOldOneIsDeleted() {
        val a = Phone().apply { write(3); create() }
        val b = Phone().join().apply { write(2); sync.sync() }
        val c = Phone().join()
        assertNull(a.sync.moveTo("Datos/Urdimbre").problem)
        assertEquals("Urdimbre", a.sync.status.oldFolder)
        b.write()
        a.write()
        assertNull(b.sync.sync().problem)
        assertEquals("Datos/Urdimbre", b.folder)
        assertTrue(filesIn("Urdimbre").isNotEmpty(), "c has not come yet")
        assertEquals(listOf(null, null, null), problems(c, a, b))
        assertEquals("Datos/Urdimbre", c.folder)
        assertEquals(emptyList(), filesIn("Urdimbre"))
        problems(a, b, c)
        assertEquals(listOf<String?>(null, null, null), listOf(a, b, c).map { it.sync.status.oldFolder })
        problems(a, b, c)
        assertEquals(7, a.log.texts().size)
        assertEquals(a.log.all, b.log.all)
        assertEquals(a.log.all, c.log.all)
        assertEquals(2, a.log.all.size)
    }

    @Test
    fun whatAPhoneWithAnOlderVersionLeavesInTheOldFolderIsRead() {
        val a = Phone().apply { write(2); create() }
        val old = world.Phone(MemoryLog(world.newDevice(), world::newDevice))
        // The older version does not know the announcement. Here, it just does not see it.
        fun oldEngine() = SyncEngine(old.log, old.store, Blind(server.at("Urdimbre")), world.crypto, { world.time })
        oldEngine().join(PASSWORD)
        a.sync.moveTo("Datos")
        old.log.write("tarde")
        oldEngine().sync()
        assertEquals(1, a.sync.sync().received)
        assertTrue("tarde" in a.log.texts())
        assertEquals("Urdimbre", a.sync.status.oldFolder)
        // It is not read again and again.
        val before = server.downloaded
        assertEquals(0, a.sync.sync().received)
        assertTrue(server.downloaded - before < 1000)
        // Months later nobody waits for it.
        world.time += 100 * DAY
        a.sync.sync()
        assertNull(a.sync.status.oldFolder)
        assertOnlyTheNotice("Urdimbre")
        // An older version puts its part back there, and once updated it goes after the rest.
        old.log.write("más tarde")
        oldEngine().sync()
        assertEquals(listOf("Datos"), assertFailsWith<FolderMoved> {
            SyncEngine(old.log, old.store, server.at("Urdimbre"), world.crypto, { world.time }).sync()
        }.to.takeLast(1))
    }

    private fun assertOnlyTheNotice(folder: String) =
        assertEquals(listOf(MOVED_FILE), filesIn(folder).map { it.substringAfterLast('/') })

    private class Blind(private val real: RemoteFolder) : RemoteFolder by real {
        override fun list(path: String) = real.list(path)?.filter { it.name != MOVED_FILE }
        override fun get(path: String) = if (path.endsWith(MOVED_FILE)) null else real.get(path)
    }

    @Test
    fun thePersonCanDeleteTheOldFolderWithoutWaiting() {
        val a = Phone().apply { write(2); create() }
        val b = Phone().join()
        val c = Phone().join()
        a.sync.moveTo("Datos")
        assertNull(a.sync.deleteOldFolders().problem)
        assertNull(a.sync.status.oldFolder)
        assertOnlyTheNotice("Urdimbre")
        // Whoever comes late still finds the way, and nothing of theirs is lost.
        b.write()
        assertNull(b.sync.sync().problem)
        assertEquals("Datos", b.folder)
        assertNull(b.sync.status.oldFolder)
        c.write()
        assertNull(c.sync.sync().problem)
        assertEquals("Datos", c.folder)
        repeat(2) { problems(a, b, c) }
        assertEquals(4, a.log.texts().size)
        assertEquals(a.log.all, b.log.all)
        assertEquals(a.log.all, c.log.all)
        assertOnlyTheNotice("Urdimbre")
    }

    @Test
    fun oneCanGoBackToAFolderDeletedWithoutWaiting() {
        for (cut in 0..60) {
            server.files.keys.toList().forEach(server::delete)
            server.list("")?.filter { it.isFolder }?.forEach { server.delete(it.name) }
            val a = Phone().apply { write(); create() }
            val b = Phone().join()
            a.sync.moveTo("Datos")
            a.sync.deleteOldFolders()
            server.failAfter = cut
            a.sync.moveTo("Urdimbre")
            server.failAfter = Int.MAX_VALUE
            b.write()
            repeat(4) { problems(b, a) }
            assertEquals(listOf(null, null), problems(b, a), "cut $cut")
            assertEquals(a.folder, b.folder, "cut $cut")
            assertEquals(2, a.log.texts().size, "cut $cut")
            assertEquals(a.log.all, b.log.all, "cut $cut")
        }
    }

    @Test
    fun whoComesLateGoesThroughAllTheMoves() {
        val a = Phone().apply { write(); create() }
        val b = Phone().join()
        a.sync.moveTo("Datos")
        a.sync.deleteOldFolders()
        a.sync.moveTo("Lejos")
        assertOnlyTheNotice("Datos")
        // And with a move that started from a place where b had never been.
        a.sync.moveTo("Urdimbre")
        a.sync.moveTo("Cerca")
        b.write()
        assertNull(b.sync.sync().problem)
        assertEquals("Cerca", b.folder)
        assertEquals(2, b.log.texts().size)
    }

    @Test
    fun ifTheDataAreNotWhereTheNoticeSaysThePersonIsAsked() {
        val a = Phone().apply { write(); create() }
        val b = Phone().join()
        a.sync.moveTo("Datos")
        server.delete("Datos")
        b.write()
        assertEquals(Problem.Moved, b.sync.sync().problem)
        assertNull(server.list("Datos"))
        // The one that was already there puts everything back, and then b finds it.
        assertNull(a.sync.sync().problem)
        assertNull(b.sync.sync().problem)
        assertEquals("Datos", b.folder)
        assertEquals(2, b.log.texts().size)
    }

    @Test
    fun severalMovesInARow() {
        val a = Phone().apply { write(2); create() }
        val b = Phone().join()
        for (folder in listOf("Uno", "Dos/Urdimbre", "Dos")) assertNull(a.sync.moveTo(folder).problem)
        b.write()
        assertNull(b.sync.sync().problem)
        assertEquals("Dos", b.folder)
        repeat(4) { problems(a, b) }
        assertEquals(a.log.all, b.log.all)
        assertTrue(server.files.keys.all { it.startsWith("Dos/0001-") }, "${server.files.keys}")
        // Once it is clean, one can go back to where it was.
        assertNull(b.sync.moveTo("Urdimbre").problem)
        repeat(3) { problems(a, b) }
        assertEquals("Urdimbre", a.folder)
        assertEquals(a.log.all, b.log.all)
        assertEquals(2, a.log.all.size)
        assertTrue(server.files.keys.all { it.startsWith("Urdimbre/0001-") }, "${server.files.keys}")
    }

    @Test
    fun itDoesNotGoWhereThereAreOtherData() {
        val a = Phone().apply { write(); create() }
        val other = Phone(account.copy(folder = "Otra")).apply { write(); create() }
        assertEquals(Problem.AlreadyCreated, a.sync.moveTo("Otra").problem)
        assertEquals("Urdimbre", a.folder)
        assertEquals(listOf(null, null), problems(a, other))
        assertEquals(1, a.log.texts().size)
        assertNull(a.sync.moveTo("Urdimbre").problem)
        assertEquals("Urdimbre", a.folder)
    }

    @Test
    fun twoPhonesMovingAtOnceEndUpTogether() {
        val a = Phone().apply { write(); create() }
        val b = Phone().join()
        // b announces its move while a is in the middle of its own.
        var isDone = false
        val slow = Sync(a.log, a.secrets, world.crypto, { place ->
            val real = server.at(whole(place))
            object : RemoteFolder by real {
                override fun create(path: String, bytes: ByteArray): Boolean {
                    if (path.endsWith(MOVED_FILE) && !isDone) {
                        isDone = true
                        assertNull(b.sync.moveTo("De b").problem)
                    }
                    return real.create(path, bytes)
                }
            }
        }, { world.time })
        assertNull(slow.moveTo("De a").problem)
        assertEquals("De b", a.folder)
        assertEquals(emptyList(), filesIn("De a"))
        a.write()
        repeat(3) { problems(a, b) }
        assertEquals(a.log.all, b.log.all)
        assertEquals(emptyList(), filesIn("Urdimbre"))
    }

    @Test
    fun aPasswordChangedAfterMovingIsAskedForInTheNewFolder() {
        val a = Phone().apply { write(); create() }
        val b = Phone().join()
        a.sync.moveTo("Datos")
        assertNull(a.sync.changePassword("otra clave distinta").problem)
        b.write()
        assertEquals(Problem.PasswordChanged, b.sync.sync().problem)
        assertNull(b.sync.enterNewPassword("otra clave distinta").problem)
        problems(a, b)
        assertEquals("Datos", b.folder)
        assertEquals(a.log.all, b.log.all)
        assertEquals(emptyList(), filesIn("Urdimbre"))
    }

    @Test
    fun anotherAddressOfTheSameServerAlsoFollows() {
        val a = Phone().apply { write(); create() }
        val b = Phone(account.copy(url = "https://nube.example.org/remote.php/dav/files/ana/Urdimbre", folder = "")).join()
        a.sync.moveTo("Datos/Urdimbre")
        assertNull(b.sync.sync().problem)
        assertEquals(listOf("remote.php", "dav", "files", "ana", "Datos", "Urdimbre"), b.sync.account!!.path())
        // If it cannot be found from there, it says so instead of leaving the data in two places.
        val c = Phone(account.copy(url = "https://nube.example.org/remote.php/dav/files/ana/Otra", folder = ""))
        val d = Phone(account.copy(folder = "Otra")).apply { write(); create() }
        c.join()
        d.sync.moveTo("Lejos")
        server.delete("Lejos")
        assertEquals(Problem.Moved, c.sync.sync().problem)
        assertNull(server.list("Lejos"))
    }

    @Test
    fun aDamagedAnnouncementStopsInsteadOfGuessing() {
        val a = Phone().apply { write(); create() }
        val b = Phone().join()
        a.sync.moveTo("Datos")
        val name = server.files.keys.single { it.endsWith(MOVED_FILE) }
        server.replace(name, byteArrayOf(1, 2, 3))
        assertEquals(Problem.Moved, b.sync.sync().problem)
        assertEquals("Urdimbre", b.folder)
    }

    @Test
    fun cuttingItOffAtAnyCallLosesNothing() {
        for (cut in 0..70) {
            server.files.keys.toList().forEach(server::delete)
            server.list("")?.filter { it.isFolder }?.forEach { server.delete(it.name) }
            val a = Phone().apply { write(3); create() }
            val b = Phone().join().apply { write(2) }
            server.failAfter = cut
            a.sync.moveTo("Datos/Urdimbre")
            server.failAfter = Int.MAX_VALUE
            a.write()
            b.write()
            repeat(4) { assertEquals(listOf(null, null), problems(b, a), "cut $cut") }
            assertEquals(7, a.log.texts().size, "cut $cut ${a.folder} ${b.folder} ${a.log.all.mapValues { it.value.size }} ${b.log.all.mapValues { it.value.size }} ${server.files.keys}")
            assertEquals(a.log.all, b.log.all, "cut $cut")
            assertEquals(a.folder, b.folder, "cut $cut")
            assertEquals(2, a.log.all.size, "no phone was taken for another")
            // Only the good one is left, whichever it was.
            assertTrue(server.files.keys.all { it.startsWith("${a.folder}/") }, "cut $cut: ${server.files.keys}")
        }
    }

    @Test
    fun aPhoneThatNobodyKnewOfDoesNotBringTheOldFolderBack() {
        val a = Phone().apply { create() }
        val b = Phone().join()
        a.write()
        a.sync.moveTo("Datos")
        assertNull(a.sync.status.oldFolder)
        b.write()
        assertEquals(Problem.Moved, b.sync.sync().problem)
        assertNull(server.list("Urdimbre"))
        b.join(account.copy(folder = "Datos"))
        assertEquals(2, b.log.texts().size)
    }

    @Test
    fun manyLivesWithFailuresAtRandom() {
        for (seed in 1..(System.getProperty("lives")?.toInt() ?: 60)) {
            server.files.keys.toList().forEach(server::delete)
            server.list("")?.filter { it.isFolder }?.forEach { server.delete(it.name) }
            val random = Random(seed)
            val phones = listOf(Phone().apply { write(); create() }, Phone().join(), Phone().join())
            var written = 1
            server.failures = random
            repeat(40) {
                val phone = phones.random(random)
                when (random.nextInt(10)) {
                    in 0..4 -> random.nextInt(1, 4).let { phone.write(it); written += it }
                    5 -> phone.sync.moveTo(listOf("Urdimbre", "Uno", "Dos/Tres").random(random))
                    else -> phone.sync.sync()
                }
                world.time += 60_000
            }
            server.failures = null
            repeat(12) { problems(*phones.toTypedArray()) }
            assertEquals(listOf(null, null, null), problems(*phones.toTypedArray()), "seed $seed")
            for (phone in phones) {
                assertEquals(phones[0].folder, phone.folder, "seed $seed")
                assertEquals(written, phone.log.texts().distinct().size, "seed $seed")
                assertEquals(phones[0].log.all, phone.log.all, "seed $seed")
            }
            assertNotNull(phones[0].folder)
        }
    }

    @Test
    fun aNewDeviceFindsWhereTheDataAre() {
        val phone = Phone().apply { write(2); create() }
        val computer = Phone()
        server.at("Fotos/2026").makeFolder("Verano")
        assertEquals("Urdimbre", computer.sync.find(account).getOrThrow())
        assertNull(phone.sync.moveTo("Datos/Mis cosas/Urdimbre").problem)
        assertEquals("Datos/Mis cosas/Urdimbre", computer.sync.find(account).getOrThrow())
        // Looking for it leaves nothing kept.
        assertNull(computer.secrets.secret)
        computer.join(account.copy(folder = "Datos/Mis cosas/Urdimbre"))
        assertEquals(phone.log.all, computer.log.all)
    }

    @Test
    fun whoConnectsGoesToTheDataUnlessTheyChoseTheFolder() {
        fun look(folder: String = account.folder, isChosen: Boolean = false) =
            Phone().sync.folderWithData(account.copy(folder = folder), isChosen).getOrThrow()
        assertNull(look())
        val phone = Phone().apply { write(2); create() }
        assertEquals(account.folder, look())
        assertNull(phone.sync.moveTo("Datos/Mis cosas/Urdimbre").problem)
        assertEquals("Datos/Mis cosas/Urdimbre", look())
        assertNull(look(isChosen = true))
        assertNull(look(folder = "Otra"))
        assertEquals("Datos/Mis cosas/Urdimbre", look(folder = "Datos/Mis cosas/Urdimbre", isChosen = true))
    }

    @Test
    fun aNewDeviceIsNotStoppedByWhatIsLeftOfTheOldFolder() {
        val phone = Phone().apply { write(2); create() }
        val late = Phone().join()
        assertNull(phone.sync.moveTo("Datos/Urdimbre").problem)
        // The late one has not come yet, so the old folder is still there, with its notice.
        val computer = Phone().join(account.copy(folder = Phone().sync.find(account).getOrThrow()!!))
        assertNull(computer.sync.sync().problem)
        assertEquals("Datos/Urdimbre", computer.folder)
        assertNull(phone.sync.deleteOldFolders().problem)
        assertEquals("Datos/Urdimbre", Phone().sync.find(account).getOrThrow())
        late.write()
        assertNull(late.sync.sync().problem)
        assertEquals("Datos/Urdimbre", late.folder)
    }

    @Test
    fun amongSeveralFoldersWithDataItPrefersTheOneOfTheApp() {
        val old = account.copy(folder = "Antes")
        assertNull(Phone().sync.create(old, PASSWORD).problem)
        assertEquals("Antes", Phone().sync.find(account).getOrThrow())
        assertNull(Phone().sync.create(account.copy(folder = "Datos/Urdimbre"), PASSWORD).problem)
        assertEquals("Datos/Urdimbre", Phone().sync.find(account).getOrThrow())
    }

    @Test
    fun theAppForTryingThingsDoesNotReachTheDataOfTheRealOne() {
        val real = Phone().apply { write(3); create() }
        val before = server.files.toMap()
        Edition.set(isTrial = true)
        try {
            val account = account.copy(folder = Sync.OWN_FOLDER)
            assertEquals("Urdimbre-debug", account.folder)
            val trial = Phone(account)
            assertNull(trial.sync.folderWithData(account, isChosen = false).getOrThrow())
            assertNull(trial.sync.find(account).getOrThrow())
            assertEquals("Urdimbre/Urdimbre-debug", trial.sync.locate(account, "Urdimbre").getOrThrow())
            trial.apply { write(); create() }
            assertEquals(before, server.files.filterKeys { it.startsWith("Urdimbre/") })
            assertEquals("Urdimbre-debug", Phone().sync.find(account).getOrThrow())
        } finally {
            Edition.set(isTrial = false)
        }
        assertEquals("Urdimbre", Phone().sync.find(account).getOrThrow())
        assertEquals(3, Phone().join().log.texts().size)
        assertNull(real.sync.sync().problem)
    }

    @Test
    fun itSaysThatThereAreNoDataOrThatItCouldNotLook() {
        server.at("Fotos/2026").makeFolder("Verano")
        assertNull(Phone().sync.find(account).getOrThrow())
        server.failAfter = 2
        assertEquals(Problem.Offline, (Phone().sync.find(account).exceptionOrNull() as SyncException).problem)
    }

    @Test
    fun lookingInAnEnormousServerEnds() {
        for (a in 1..30) for (b in 1..30) server.makeFolder("a$a").also { server.makeFolder("a$a/b$b") }
        server.calls = 0
        assertNull(Phone().sync.find(account).getOrThrow())
        assertTrue(server.calls <= 151, "${server.calls}")
    }

    @Test
    fun aPhoneCutOffWhileFollowingDoesNotGoOnAlone() {
        for (cut in 1..40) {
            server.files.keys.toList().forEach(server::delete)
            server.list("")?.filter { it.isFolder }?.forEach { server.delete(it.name) }
            val a = Phone().apply { write(); create() }
            val b = Phone().join().apply { write(); sync.sync() }
            a.sync.moveTo("Uno")
            server.failAfter = cut
            b.sync.sync()
            server.failAfter = Int.MAX_VALUE
            assertNull(a.sync.moveTo("Dos").problem)
            b.write()
            if (b.sync.sync().problem == Problem.Moved) b.join(account.copy(folder = "Dos"))
            repeat(3) { assertEquals(listOf(null, null), problems(a, b), "cut $cut") }
            assertEquals("Dos", b.folder, "cut $cut")
            assertEquals(3, a.log.texts().distinct().size, "cut $cut")
            assertEquals(a.log.all, b.log.all, "cut $cut")
        }
    }

    /** Deleting old folders at any time may leave a phone asking where to go, but never writing on its own. */
    @Test
    fun manyLivesDeletingOldFolders() {
        for (seed in 1..(System.getProperty("lives")?.toInt() ?: 60)) {
            server.files.keys.toList().forEach(server::delete)
            server.list("")?.filter { it.isFolder }?.forEach { server.delete(it.name) }
            val random = Random(seed)
            val phones = listOf(Phone().apply { write(); create() }, Phone().join(), Phone().join())
            var written = 1
            server.failures = random
            repeat(40) {
                val phone = phones.random(random)
                when (random.nextInt(10)) {
                    in 0..3 -> { phone.write(); written++ }
                    4 -> phone.sync.moveTo(listOf("Urdimbre", "Uno", "Dos/Tres").random(random))
                    5 -> phone.sync.deleteOldFolders()
                    else -> phone.sync.sync()
                }
                world.time += 60_000
            }
            server.failures = null
            repeat(12) { problems(*phones.toTypedArray()) }
            val folder = phones.first { it.sync.sync().problem == null }.folder!!
            for (phone in phones) {
                val problem = phone.sync.sync().problem
                assertTrue(problem == null || problem == Problem.Moved, "seed $seed: $problem")
                if (problem == null) assertEquals(folder, phone.folder, "seed $seed") else phone.join(account.copy(folder = folder))
            }
            repeat(3) { problems(*phones.toTypedArray()) }
            for (phone in phones) {
                assertEquals(written, phone.log.texts().distinct().size, "seed $seed")
                assertEquals(phones[0].log.all, phone.log.all, "seed $seed")
            }
        }
    }
}
