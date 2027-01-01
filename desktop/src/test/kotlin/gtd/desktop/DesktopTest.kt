// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.core.log.ChangeLog
import gtd.sync.Account
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SecretStore
import gtd.sync.Sync
import gtd.sync.SyncException
import gtd.sync.Problem
import gtd.sync.UnreadableSecrets
import gtd.sync.WebDavFolder
import gtd.ui.capture
import gtd.ui.clarify
import gtd.ui.inbox
import gtd.ui.step
import gtd.ui.Clarified
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class DesktopTest {
    private val root = Files.createTempDirectory("gtd-desktop").toFile()
    private fun home(name: String) = Home(File(root, name))

    @AfterTest fun clean() { root.deleteRecursively() }

    private fun release(version: String, vararg files: String) =
        """{"tag_name":"v$version","assets":[${files.joinToString { """{"name":"urdimbre-$version$it"}""" }}],"body":"x"}"""

    @Test fun `a new version is told once, and only if it has a file for this system`() {
        var answer: String? = "[" + release("0.3.10", ".apk", "-linux.tar.gz") + "," + release("0.3.9", "-linux.tar.gz") + "," +
            release("0.3.11", ".apk") + "," + release("0.3.12", "-windows.zip") + "," + release("9/../../evil", "-linux.tar.gz") + "]"
        fun updates(current: String) = Updates(home("a"), current, "linux.tar.gz") { answer }
        assertNull(updates("0.3.10").apply { look() }.newer)
        val old = updates("0.3.9").apply { look() }
        assertEquals("0.3.10", old.untold)
        assertEquals("https://github.com/NOAFS/urdimbre/releases/tag/v0.3.10", old.page)
        // Something strange in the answer, or no answer, does not take away what was known.
        for (strange in listOf(null, "", "{}", """[{"tag_name":3}]""")) {
            answer = strange
            old.look()
            assertEquals("0.3.10", old.newer)
        }
        answer = "[" + release("0.3.10", "-linux.tar.gz") + "]"
        old.leaveForLater()
        assertNull(old.untold)
        val again = updates("0.3.9").apply { look() }
        assertEquals("0.3.10" to null, again.newer to again.untold)
        answer = "[" + release("0.4.0", "-linux.tar.gz") + "]"
        assertEquals("0.4.0", again.apply { look() }.untold)
        again.turn(false)
        assertNull(again.newer)
        assertFalse(updates("0.3.9").isOn)
    }

    private class MemorySecrets : SecretStore {
        private var secret: String? = null
        override fun load() = secret
        override fun save(secret: String?) { this.secret = secret }
    }

    /** A server in memory, that can be switched off. */
    private class Server : RemoteFolder {
        val files = ConcurrentHashMap<String, ByteArray>()
        val folders: MutableSet<String> = ConcurrentHashMap.newKeySet()
        @Volatile var isOff = false
        override val serverTime = null
        private fun <T> on(work: () -> T): T = if (isOff) throw SyncException(Problem.Offline) else work()
        override fun list(path: String): List<RemoteFile>? = on {
            val prefix = if (path.isEmpty()) "" else "$path/"
            if (path !in folders && folders.isEmpty()) return@on null
            folders.filter { it.isNotEmpty() && it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }.map { RemoteFile(it.removePrefix(prefix), true, 0, null) } +
                files.filter { it.key.startsWith(prefix) && '/' !in it.key.removePrefix(prefix) }
                    .map { RemoteFile(it.key.removePrefix(prefix), false, it.value.size.toLong(), null) }
        }
        override fun get(path: String) = on { files[path] }
        override fun create(path: String, bytes: ByteArray) = on { files.putIfAbsent(path, bytes) == null }
        override fun delete(path: String) { on { files.remove(path) } }
        override fun makeFolder(path: String) { on { folders += path; folders += "" } }
        override fun deleteIfEmpty() = Unit

        /** One folder of this server. */
        fun at(root: String): RemoteFolder = object : RemoteFolder {
            override val serverTime = null
            private fun full(path: String) = listOf(root, path).filter { it.isNotEmpty() }.joinToString("/")
            override fun list(path: String) = full(path).let { if (it.isEmpty() || it in folders) this@Server.list(it) else on { null } }
            override fun get(path: String) = this@Server.get(full(path))
            override fun create(path: String, bytes: ByteArray) = this@Server.create(full(path), bytes)
            override fun delete(path: String) = on {
                val gone = full(path)
                files.keys.removeIf { it == gone || it.startsWith("$gone/") }
                folders.removeIf { it == gone || it.startsWith("$gone/") }
                Unit
            }
            override fun makeFolder(path: String) {
                val names = full(path).split('/')
                for (n in 1..names.size) this@Server.makeFolder(names.take(n).joinToString("/"))
            }
            override fun deleteIfEmpty() {
                if (list("")?.isEmpty() == true) on { folders.remove(root) }
            }
        }
    }

    private val account = Account("https://x/", "ana", "server-pass", "Urdimbre")
    private val password = "una contraseña larga"

    private fun wait(what: String, seconds: Int = 15, until: () -> Boolean) {
        repeat(seconds * 20) { if (until()) return else Thread.sleep(50) }
        error("It did not happen: $what")
    }

    private fun Program.names() = store.data.actions.values.map { it.name }.toSet()

    @Test
    fun `secrets are kept with what this system offers`() {
        val home = home("a")
        val keeper = { systemKeeper(home, "sync.key", home.folder.path) }
        val secrets = DesktopSecrets(home, keeper())
        assertNull(secrets.load())
        secrets.save("contraseña")
        secrets.save("contraseña 2")
        assertFalse("contraseña" in home.file("sync.secret").readText())
        assertEquals("contraseña 2", DesktopSecrets(home, keeper()).load())
        println("The key is " + if (isWindows) "protected by Windows" else if (home.file("sync.key").exists()) "in a file" else "in the keyring")
        if (System.getenv("GTD_EXPECT_KEYRING") != null) assertFalse(home.file("sync.key").exists())
        secrets.save(null)
        assertNull(DesktopSecrets(home, keeper()).load())
        assertFalse(home.file("sync.key").exists())
        // Without any keyring, asking for it fails.
        assertNull(runCatching { keeper().load() }.getOrNull())
    }

    @Test
    fun `losing the key is said, and connecting again works`() {
        val home = home("a")
        DesktopSecrets(home, FileKey(home, "sync.key")).save("uno")
        home.file("sync.key").delete()
        val secrets = DesktopSecrets(home, FileKey(home, "sync.key"))
        assertFailsWith<UnreadableSecrets> { secrets.load() }
        secrets.save("dos")
        assertEquals("dos", DesktopSecrets(home, FileKey(home, "sync.key")).load())
    }

    @Test
    fun `a keyring that keeps nothing or fails leaves the key in a file`() {
        for (kept in listOf(false, true)) {
            val home = home("k$kept")
            val broken = object : KeyKeeper {
                override fun load() = if (kept) error("locked") else null
                override fun save(key: ByteArray) = Unit
                override fun delete() = error("locked")
            }
            val key = ByteArray(32) { it.toByte() }
            KeyringOrFile(broken, FileKey(home, "sync.key")).save(key)
            assertContentEquals(key, KeyringOrFile(broken, FileKey(home, "sync.key")).load())
        }
    }

    @Test
    fun `the key goes to a keyring that comes later, once it is open and if it really keeps it`() {
        val home = home("later")
        var isUnlocked = false
        var keeps = false
        var kept: ByteArray? = null
        val keyring = object : KeyKeeper {
            override val isOpen get() = isUnlocked
            override fun load() = kept
            override fun save(key: ByteArray) {
                check(isUnlocked) { "It would ask for a password" }
                if (keeps) kept = key
            }
            override fun delete() = Unit
        }
        fun door() = DataKey(home) { KeyringOrFile(keyring, FileKey(home, "data-system.key")) }
        val key = door().openOrCreate()!!
        assertContentEquals(key, door().openOrCreate())
        assertTrue(door().isNextToTheData)
        isUnlocked = true
        assertContentEquals(key, door().openOrCreate())
        assertTrue(door().isNextToTheData)
        door().keep(key, "4821")
        keeps = true
        // Without the right password it is not known whether the key in the file is good.
        assertNull(door().open("4822"))
        assertTrue(door().isNextToTheData)
        assertContentEquals(key, door().open("4821"))
        assertFalse(door().isNextToTheData)
        assertFalse(home.file("data-system.key").exists())
        assertContentEquals(key, door().open("4821"))
    }

    @Test
    fun `a copied folder is another device`() {
        val one = home("a").installation()
        assertEquals(one, home("a").installation())
        assertNotEquals(one, home("b").installation())
        if (!isWindows) assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(File(root, "a").toPath())))
    }

    @Test
    fun `only one program at a time`() {
        val turn = Turn(home("a"))
        assertTrue(turn.isMine)
        assertFailsWith<java.nio.channels.OverlappingFileLockException> { Turn(home("a")) }
        turn.end()
        Turn(home("a")).run { assertTrue(isMine); end() }
    }

    @Test
    fun `a window that is open answers, and one that is closing is waited for`() {
        val home = home("a")
        // The turn has to be of another process: Java does not let one ask twice.
        val other = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), OtherWindow::class.java.name, home.folder.path,
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            val said = other.inputStream.bufferedReader()
            assertEquals("open", said.readLine())
            assertNull(Turn.take(home, "--capture"))
            assertEquals("--capture", said.readLine())
            // From now on it no longer answers, and ends a second later.
            val turn = Turn.take(home, "")
            assertTrue(turn!!.isMine)
            turn.end()
        } finally {
            other.destroyForcibly().waitFor()
        }
    }

    @Test
    fun `an old copy of the folder put back loses nothing`() {
        val server = Server()
        val phone = Program(home("phone"), MemorySecrets()) { server }
        assertNull(phone.sync.create(account, password).problem)
        val here = home("computer")
        fun open() = Program(here, DesktopSecrets(here, FileKey(here, "sync.key"))) { server }
        open().run {
            assertNull(sync.join(account, password).problem)
            store.capture("Antes", due = store.today)
            close()
        }
        val backup = File(root, "backup")
        here.folder.copyRecursively(backup)
        open().run {
            store.capture("Después", due = store.today)
            close()
        }
        here.folder.deleteRecursively()
        backup.copyRecursively(here.folder)
        // Without network at first, so that the new change takes a number that was already used.
        server.isOff = true
        val computer = open()
        computer.store.capture("Con la copia", due = computer.store.today)
        phone.store.capture("En el teléfono", due = phone.store.today)
        server.isOff = false
        repeat(2) { for (one in listOf(computer, phone)) assertNull(one.sync.sync().problem) }
        for (one in listOf(computer, phone)) assertEquals(setOf("Antes", "Después", "Con la copia", "En el teléfono"), one.names())
        computer.close()
        phone.close()
    }

    @Test
    fun `coming back to the window does not ask for the keyring again`() {
        val home = home("a")
        DesktopSecrets(home, FileKey(home, "sync.key")).save("algo")
        var asked = 0
        val locked = object : KeyKeeper {
            override fun load(): ByteArray? { asked++; error("locked") }
            override fun save(key: ByteArray) = Unit
            override fun delete() = Unit
        }
        val sync = gtd.sync.Sync(Program(home("b"), MemorySecrets()) { Server() }.store.db, DesktopSecrets(home, locked))
        val background = Background(sync, { 1 })
        assertEquals(Problem.ConnectionLost, sync.status.problem)
        val before = asked
        background.opened()
        Thread.sleep(300)
        assertEquals(before, asked)
        background.finish(1_000)
    }

    @Test
    fun `the installer for Linux never leaves less than there was`() {
        if (isWindows) return
        val user = File(root, "user name").apply { mkdirs() }
        // Some people have this folder in another place, with a link.
        val real = File(root, "real").apply { mkdirs() }
        Files.createSymbolicLink(File(user, "share").toPath(), real.toPath())
        fun install(from: File, vararg arguments: String, path: String = System.getenv("PATH")) = ProcessBuilder("sh", File(from, "instalar.sh").path, *arguments)
            .apply { environment() += mapOf("XDG_DATA_HOME" to File(user, "share").path, "PATH" to path) }
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
        fun version(name: String) = File(root, name).also {
            File(it, "bin").mkdirs()
            File(it, "bin/Urdimbre").writeText(name)
            File("package/linux/instalar.sh").copyTo(File(it, "instalar.sh"))
        }
        val installed = File(real, "urdimbre-programa")
        // What the first versions left, with their provisional name.
        File(real, "gtd-programa/bin").mkdirs()
        File(real, "gtd-app/data").mkdirs()
        File(real, "applications").mkdirs()
        File(real, "applications/gtd-app.desktop").writeText("")
        assertEquals(0, install(version("one")))
        assertEquals(listOf("applications", "gtd-app", "urdimbre-programa"), real.list()!!.sorted())
        assertEquals(listOf("urdimbre.desktop"), File(real, "applications").list()!!.toList())
        File(real, "gtd-app").deleteRecursively()
        assertEquals("one", File(installed, "bin/Urdimbre").readText())
        assertTrue("Exec=\"${user.path}/share/urdimbre-programa/bin/Urdimbre\"" in File(real, "applications/urdimbre.desktop").readText())
        // From its own folder, by its real name.
        assertEquals(0, install(installed))
        assertEquals("one", File(installed, "bin/Urdimbre").readText())
        assertEquals(0, install(version("two")))
        assertEquals("two", File(installed, "bin/Urdimbre").readText())
        // Without space, the copy stops halfway.
        val full = File(root, "full").apply { mkdirs() }
        File(full, "cp").apply { writeText("#!/bin/sh\nmkdir -p \"\$3\"\nexit 1\n"); setExecutable(true) }
        assertNotEquals(0, install(version("three"), path = "$full:${System.getenv("PATH")}"))
        assertEquals("two", File(installed, "bin/Urdimbre").readText())
        assertEquals(listOf("applications", "urdimbre-programa"), real.list()!!.sorted())
        assertEquals(0, install(installed, "--quitar"))
        assertEquals(listOf("applications"), real.list()!!.sorted())
    }

    @Test
    fun `an address that cannot be opened is only said`() {
        val failed = ArrayList<String>()
        for (uri in listOf("file:///etc/passwd", "https://x/a|b", "")) Browser { failed += it }.openUri(uri)
        assertEquals(listOf("file:///etc/passwd", "https://x/a|b", ""), failed)
    }

    @Test
    fun `changes go and come by themselves, and the last ones on closing`() {
        val server = Server()
        val phone = Program(home("phone"), MemorySecrets()) { server }
        phone.store.capture("Regar las plantas", due = phone.store.today)
        assertNull(phone.sync.create(account, password).problem)

        val secrets = MemorySecrets()
        var computer = Program(home("computer"), secrets) { server }
        assertNull(computer.sync.join(account, password).problem)
        assertEquals(setOf("Regar las plantas"), computer.names())
        computer.store.capture("Comprar naranjas", due = computer.store.today)
        computer.close()
        phone.sync.sync()
        assertEquals(setOf("Regar las plantas", "Comprar naranjas"), phone.names())

        // Opening the program brings what the phone did meanwhile.
        phone.store.capture("Llamar", due = phone.store.today)
        phone.sync.sync()
        computer = Program(home("computer"), secrets) { server }
        wait("the program looks when it opens") { computer.names().size == 3 }

        // Without network it closes in time and loses nothing.
        server.isOff = true
        computer.store.capture("Peras", due = computer.store.today)
        computer.close()
        server.isOff = false
        computer = Program(home("computer"), secrets) { server }
        wait("what was left goes the next time") { phone.sync.sync(); phone.names().size == 4 }
        computer.close()
        phone.close()
    }

    @Test
    fun `it finds the folder that the phone moved, and follows it if it moves again`() = runBlocking {
        val server = Server()
        val open = { it: Account -> server.at(it.folder) }
        val phone = Program(home("phone"), MemorySecrets(), open = open)
        phone.store.capture("Regar las plantas", due = phone.store.today)
        assertNull(phone.sync.create(account, password).problem)
        assertNull(phone.sync.moveTo("Datos/Mis cosas/Urdimbre").problem)

        val here = home("computer")
        fun secrets() = DesktopSecrets(here, FileKey(here, "sync.key"))
        var computer = Program(here, secrets(), open = open)
        var control = ServerSync(computer.sync, computer.tasks, computer.connection)
        control.connect(account.url, account.user, account.password, "Urdimbre")
        assertEquals(gtd.ui.Connecting(isWaiting = false, folder = "Datos/Mis cosas/Urdimbre", hasData = true), control.view.connecting)

        // Closing the program halfway does not lose the way.
        computer.close()
        computer = Program(here, secrets(), open = open)
        control = ServerSync(computer.sync, computer.tasks, computer.connection)
        control.resume()
        assertEquals(true, control.view.connecting?.hasData)
        assertNull(control.start(password).problem)
        assertNull(control.view.connecting)
        assertEquals(setOf("Regar las plantas"), computer.names())
        assertFalse(here.file("connecting.secret").exists())
        assertEquals("Datos/Mis cosas/Urdimbre", secrets().load()?.let { Regex(""""folder":"([^"]*)"""").find(it) }?.groupValues?.get(1))

        assertNull(phone.sync.moveTo("Otra/Urdimbre").problem)
        computer.store.capture("Comprar naranjas", due = computer.store.today)
        assertNull(control.sync().problem)
        assertEquals("Otra/Urdimbre", control.view.folder)
        phone.sync.sync()
        assertEquals(setOf("Regar las plantas", "Comprar naranjas"), phone.names())
        assertTrue(server.files.keys.all { it.startsWith("Otra/Urdimbre/") }, "nothing goes back to the old folders")

        // And the other way round.
        assertNull(control.moveTo("").problem)
        assertNull(phone.sync.sync().problem)
        assertEquals("Urdimbre", phone.sync.status.account?.folder)
        control.disconnect()
        assertFalse(here.file("sync.key").exists())
        computer.close()
        phone.close()
    }

    @Test
    fun `another server with a folder of the same name asks for its password`() = runBlocking {
        val servers = mapOf(account.url to Server(), "https://other.example.org/dav/" to Server())
        val open = { it: Account -> servers.getValue(it.url).at(it.folder) }
        val other = account.copy(url = "https://other.example.org/dav/")
        for ((name, one) in mapOf("a" to account, "b" to other)) {
            val phone = Program(home(name), MemorySecrets(), open = open)
            assertNull(phone.sync.create(one, password).problem)
            phone.close()
        }
        val computer = Program(home("computer"), MemorySecrets(), open = open)
        val control = ServerSync(computer.sync, computer.tasks, computer.connection)
        control.connect(account.url, account.user, account.password, "Urdimbre")
        assertNull(control.start(password).problem)
        // The same place only gets the new password of the server.
        control.connect(account.url, account.user, "new", "Urdimbre")
        assertNull(control.view.connecting)
        assertEquals("new", computer.sync.account?.password)
        control.connect(other.url, other.user, other.password, "Urdimbre")
        assertEquals(true, control.view.connecting?.hasData)
        assertEquals(account.url, computer.sync.account?.url)
        computer.close()
    }

    @Test
    fun `an empty folder that the person chooses is respected`() = runBlocking {
        val server = Server()
        val open = { it: Account -> server.at(it.folder) }
        val phone = Program(home("phone"), MemorySecrets(), open = open)
        assertNull(phone.sync.create(account.copy(folder = "Datos/Urdimbre"), password).problem)
        val computer = Program(home("computer"), MemorySecrets(), open = open)
        val control = ServerSync(computer.sync, computer.tasks, computer.connection)
        control.connect(account.url, account.user, account.password, "Urdimbre")
        assertEquals("Datos/Urdimbre", control.view.connecting?.folder)
        control.chooseFolder("")
        assertEquals(gtd.ui.Connecting(isWaiting = false, folder = "Urdimbre", hasData = false), control.view.connecting)
        control.cancelConnecting()
        computer.close()
        phone.close()
    }

    @Test
    fun `the size is kept on this computer`() {
        val home = home("a")
        val zoom = DesktopZoom(home)
        assertEquals(100, zoom.percent)
        repeat(9) { zoom.step(bigger = true) }
        assertEquals(150, zoom.percent)
        assertEquals(150, DesktopZoom(home).percent)
        repeat(9) { zoom.step(bigger = false) }
        assertEquals(70, DesktopZoom(home).percent)
        for (wrong in listOf("", "0", "9999", "big")) {
            home.write("zoom", wrong.encodeToByteArray())
            assertEquals(100, DesktopZoom(home).percent, wrong)
        }
    }

    @Test
    fun `the language is kept on this computer`() {
        val before = java.util.Locale.getDefault()
        try {
            val home = home("a")
            val english = java.util.Locale.forLanguageTag("en-GB")
            assertFalse(DesktopLanguage(home, english).run { gtd.ui.Language.isSpanish })
            DesktopLanguage(home, english).choose(gtd.ui.LanguageChoice.SPANISH)
            gtd.ui.Language.isSpanish = false
            assertEquals(gtd.ui.LanguageChoice.SPANISH, DesktopLanguage(home, english).chosen)
            assertTrue(gtd.ui.Language.isSpanish)
            assertEquals("es", java.util.Locale.getDefault().language)
            DesktopLanguage(home, english).choose(gtd.ui.LanguageChoice.SYSTEM)
            assertEquals(english, java.util.Locale.getDefault())
        } finally {
            java.util.Locale.setDefault(before)
            gtd.ui.Language.isSpanish = true
        }
    }

    @Test
    fun `it waits after a change and insists without network`() {
        val server = Server()
        val home = home("a")
        val program = Program(home, MemorySecrets()) { server }
        program.sync.create(account, password)
        val log = java.util.concurrent.atomic.AtomicLong(1)
        var tries = 0
        val background = Background(program.sync, { log.get() }, afterChange = 200, retry = 100, periodic = 60_000, always = { tries++ })
        background.start()
        Thread.sleep(500)
        val before = tries
        log.incrementAndGet()
        background.changed()
        Thread.sleep(50)
        assertEquals(before, tries)
        wait("the change goes") { tries == before + 1 }
        server.isOff = true
        log.incrementAndGet()
        background.changed()
        wait("it insists") { tries >= before + 4 }
        server.isOff = false
        wait("it goes in the end") { program.sync.status.problem == null }
        background.finish(1_000)
        program.close()
    }

    @Test
    fun `what comes after synchronising waits for it to go well, and nobody waits too long for the others`() {
        val server = Server()
        val program = Program(home("a"), MemorySecrets()) { server }
        program.sync.create(account, password)
        val after = java.util.concurrent.atomic.AtomicInteger()
        var delay = 0L
        val background = Background(program.sync, { 1 }, afterwards = { after.incrementAndGet(); Thread.sleep(delay) })
        background.bring(5_000)
        assertEquals(1, after.get())
        server.isOff = true
        background.bring(5_000)
        assertEquals(1, after.get())
        server.isOff = false
        delay = 1_500
        val begun = System.nanoTime()
        background.bring(200)
        assertTrue(System.nanoTime() - begun < 1_000_000_000)
        background.finish(3_000)
        // It is closing: there is nothing to bring any more.
        background.bring(5_000)
        program.close()
    }

    /** With a Nextcloud started for the occasion. See tools/desktop-test.sh. */
    @Test
    fun `shares its data with a phone through a real Nextcloud`() {
        val (url, user, key) = System.getProperty("nextcloud")?.split(",") ?: return
        val account = Account(url, user, key, "prueba-${System.nanoTime()}")
        val open = { it: Account -> WebDavFolder(it, requireHttps = false) }
        val phone = Program(home("phone"), MemorySecrets(), open = open)
        val computer = Program(home("computer"), open = open)
        phone.store.capture("Regar las plantas")
        assertNull(phone.sync.create(account, password).problem)
        assertEquals(Problem.WrongPassword, computer.sync.join(account, "otra que no es").problem)
        assertNull(computer.sync.join(account, password).problem)
        val (task, _) = computer.store.clarify(computer.store.inbox.single(), Clarified.ACTION)
        assertNull(computer.sync.sync().problem)
        // Both change the same task before knowing about each other.
        assertNull(phone.sync.sync().problem)
        val onPhone = phone.store.data.actions.getValue(task!!.id)
        phone.store.save(onPhone.copy(note = "Las del balcón"))
        computer.store.save(computer.store.data.actions.getValue(task.id).copy(minutes = 10))
        repeat(2) { for (one in listOf(phone, computer)) assertNull(one.sync.sync().problem) }
        for (one in listOf(phone, computer)) {
            val now = one.store.data.actions.getValue(task.id)
            assertEquals("Las del balcón" to 10, now.note to now.minutes)
            assertTrue(one.store.inbox.isEmpty())
        }
        // The phone takes everything to another folder: this one follows, and a new one finds it.
        val moved = "${account.folder}-b"
        assertNull(phone.sync.moveTo("$moved/Mis cosas/Urdimbre").problem)
        phone.store.capture("Llamar")
        assertNull(phone.sync.sync().problem)
        assertNull(computer.sync.sync().problem)
        assertEquals("$moved/Mis cosas/Urdimbre", computer.sync.status.account?.folder)
        assertEquals("Llamar", computer.store.inbox.single().text)
        assertNull(phone.sync.sync().problem)
        val root = WebDavFolder(account.copy(folder = ""), requireHttps = false)
        assertNull(root.list(account.folder), "the old folder is gone")
        val other = Program(home("other"), MemorySecrets(), open = open)
        val control = ServerSync(other.sync, other.tasks, other.connection, requireHttps = false)
        runBlocking { control.connect(account.url, account.user, account.password, "Urdimbre") }
        assertEquals("$moved/Mis cosas/Urdimbre", control.view.connecting?.folder)
        assertNull(runBlocking { control.start(password) }.problem)
        assertEquals("Llamar", other.store.inbox.single().text)
        for (one in listOf(phone, computer, other)) one.close()
        root.delete(moved)
    }
}

/** Another window: it answers once, and then takes a second to close. */
object OtherWindow {
    @JvmStatic
    fun main(arguments: Array<String>) {
        val home = Home(File(arguments[0]))
        val turn = Turn(home)
        check(turn.isMine)
        println("open")
        val show = home.file(Turn.SHOW)
        while (!show.exists()) Thread.sleep(50)
        println(show.readText())
        show.delete()
        while (!show.exists()) Thread.sleep(50)
        Thread.sleep(1_000)
        turn.end()
    }
}
