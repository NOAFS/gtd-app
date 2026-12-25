// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Against a real server, only when asked for: -Pwebdav=address,user,password. It creates a folder
 * of its own and deletes nothing else. tools/webdav-test.sh starts servers just for this.
 */
class RealServerTest {
    private val server = System.getProperty("webdav")?.split(",")
    private val account = server?.let { (url, user, password) ->
        Account(url, user, password, "prueba gtd ñ/${System.nanoTime()}")
    }
    private var devices = 0

    private inner class Phone {
        val log = MemoryLog("x${++devices}") { "x${++devices}" }
        val sync = Sync(log, MemorySecrets(), open = { WebDavFolder(it, requireHttps = false) })
        fun works(result: SyncResult) = assertNull(result.problem)
    }

    @Test
    fun `everything works against the server`() {
        account ?: return
        val folder = WebDavFolder(account, requireHttps = false)
        folder.check()
        assertNull(folder.list())
        assertNull(folder.get("nada"))
        folder.makeFolder("a b/ñ")
        folder.makeFolder("a b/ñ")
        assertTrue(folder.create("a b/ñ/uno.age", byteArrayOf(1, 2)))
        assertFalse(folder.create("a b/ñ/uno.age", byteArrayOf(3)))
        assertEquals(listOf(1, 2), folder.get("a b/ñ/uno.age")?.map { it.toInt() })
        assertEquals(listOf("uno.age" to 2L), folder.list("a b/ñ")?.map { it.name to it.size })
        assertTrue(folder.serverTime!! - folder.list("a b/ñ")!!.single().modified!! in -5_000..60_000)
        folder.replace("a b/ñ/uno.age", byteArrayOf(4))
        folder.replace("a b/ñ/dos.age", byteArrayOf(5))
        assertEquals(listOf(4, 5), listOf("uno", "dos").map { folder.get("a b/ñ/$it.age")!!.single().toInt() })
        assertEquals(2, folder.list("a b/ñ")!!.size)
        folder.delete("a b")
        folder.delete("a b")
        assertEquals(emptyList(), folder.list())

        val one = Phone()
        one.log.write("a")
        assertEquals(false, one.sync.hasData(account).getOrThrow())
        one.works(one.sync.create(account, "una contraseña larga"))
        repeat(35) {
            one.log.write("b$it")
            one.works(one.sync.sync())
        }
        val two = Phone()
        assertEquals(true, two.sync.hasData(account).getOrThrow())
        assertEquals(Problem.WrongPassword, two.sync.join(account, "otra contraseña").problem)
        assertNull(two.sync.status.account)
        two.works(two.sync.join(account, "una contraseña larga"))
        two.log.write("c")
        two.works(two.sync.sync())
        one.works(one.sync.changePassword("otra contraseña larga"))
        assertEquals(Problem.PasswordChanged, two.sync.sync().problem)
        two.log.write("d")
        two.works(two.sync.enterNewPassword("otra contraseña larga"))
        one.works(one.sync.sync())
        assertEquals(38, one.log.texts().size)
        assertEquals(one.log.all, two.log.all)
        assertTrue(kotlin.math.abs(one.sync.clockOffset!!) < 5_000)

        val wrong = Phone().sync.hasData(account.copy(password = "mal")).exceptionOrNull()
        if (server!![1] != "anonymous") assertEquals(Problem.AccessDenied, (wrong as SyncException).problem)
        WebDavFolder(account.copy(folder = ""), requireHttps = false).delete("prueba gtd ñ")
    }

    @Test
    fun `the data move to another folder of the server`() {
        account ?: return
        val base = "prueba traslado ñ/${System.nanoTime()}"
        val inRoot = account.copy(folder = "$base/Urdimbre")
        WebDavFolder(account.copy(folder = base), requireHttps = false).makeFolder("Mis datos & más")
        val one = Phone()
        val two = Phone()
        one.log.write("a")
        one.works(one.sync.create(inRoot, "una contraseña larga"))
        two.works(two.sync.join(inRoot, "una contraseña larga"))
        assertEquals(setOf("Mis datos & más", "Urdimbre"), one.sync.folders(inRoot, base).getOrThrow().toSet())
        val target = one.sync.locate(inRoot, "$base/Mis datos & más").getOrThrow()
        assertEquals("$base/Mis datos & más/Urdimbre", target)
        one.works(one.sync.moveTo(target))
        two.log.write("b")
        two.works(two.sync.sync())
        assertEquals(target, two.sync.account?.folder)
        one.works(one.sync.sync())
        assertEquals(listOf("a", "b"), one.log.texts().sorted())
        assertEquals(one.log.all, two.log.all)
        assertNull(one.sync.status.oldFolder)
        assertNull(WebDavFolder(inRoot, requireHttps = false).list())
        // And back to where it was.
        one.works(one.sync.moveTo("$base/Urdimbre"))
        two.works(two.sync.sync())
        assertEquals("$base/Urdimbre", two.sync.account?.folder)
        WebDavFolder(account.copy(folder = ""), requireHttps = false).delete("prueba traslado ñ")
    }

    /** -Plogin=file: writes there the address to open, and waits for somebody to accept. */
    @Test
    fun `Nextcloud gives an account through the browser`() {
        val file = File(System.getProperty("login") ?: return)
        val login = NextcloudLogin.start(server!!.first().substringBefore("/remote.php"), "gtd-prueba", requireHttps = false)
        file.writeText(login.browserUrl)
        val granted = generateSequence { Thread.sleep(1000); login.finish("gtd-login") ?: Unit }.take(60)
            .firstNotNullOf { it as? Account }
        assertEquals(server.first(), granted.url)
        assertEquals(false, Phone().sync.hasData(granted).getOrThrow())
    }
}
