// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a phone remembers of its connection, and what happens when it can no longer read it. */
class SyncTest {
    private class Secrets : SecretStore {
        var secret: String? = null
        var isBroken = false
        override fun load() = if (isBroken) throw UnreadableSecrets() else secret
        override fun save(secret: String?) {
            this.secret = secret
            isBroken = false
        }
    }

    private val world = World()
    private val log = MemoryLog(world.newDevice(), world::newDevice)
    private val secrets = Secrets()
    private val account = Account("https://nube.example.org", "ana", "secreta", "GTD")
    private val password = "una clave de prueba"

    /** As after starting the app. */
    private fun start() = Sync(log, secrets, world.crypto, { world.folder }, { world.time })

    private fun connected() {
        log.write("antes")
        assertNull(start().create(account, password).problem)
    }

    @Test
    fun neverConnectedIsNotAProblem() {
        val sync = start()
        assertEquals(SyncStatus(null), sync.status)
        assertFalse(sync.status.isOn)
        assertEquals(Problem.NothingToJoin, sync.sync().problem)
        assertEquals(SyncStatus(null), sync.status)
    }

    @Test
    fun aFolderCalledTheSameInAnotherPlaceIsAnotherOne() {
        connected()
        val sync = start()
        assertTrue(sync.isSameFolder(account.copy(password = "nueva")))
        assertTrue(sync.isSameFolder(account.copy(url = account.url.trimEnd('/'))))
        for (other in listOf(
            account.copy(url = "https://otra.example.org/remote.php/dav/files/ana/"), account.copy(url = account.url.replace("https://", "https://otra.")),
            account.copy(url = account.url + "mas/"), account.copy(user = "luis"), account.copy(folder = "Otra"),
        )) assertFalse(sync.isSameFolder(other), "${other.url} ${other.user} ${other.folder}")
        assertFalse(Sync(MemoryLog("x") { "y" }, Secrets(), world.crypto, { world.folder }, { world.time }).isSameFolder(account))
    }

    @Test
    fun losingTheConnectionIsSaidUntilConnectingAgain() {
        connected()
        secrets.isBroken = true
        val sync = start()
        assertEquals(SyncStatus(null, problem = Problem.ConnectionLost), sync.status)
        assertTrue(sync.status.isOn)
        assertEquals(Problem.ConnectionLost, sync.sync().problem)
        assertEquals(Problem.ConnectionLost, sync.reconnect(account).problem)
        assertEquals(true, sync.hasData(account).getOrThrow())
        assertEquals(Problem.WrongPassword, sync.join(account, "otra cosa").problem)
        assertEquals(SyncStatus(null, problem = Problem.ConnectionLost), sync.status)

        log.write("sin conexión")
        assertNull(sync.join(account, password).problem)
        assertNull(sync.status.problem)
        assertNotNull(start().status.account)
        val other = Sync(MemoryLog(world.newDevice(), world::newDevice).also { newLog = it }, Secrets(), world.crypto, { world.folder }, { world.time })
        assertNull(other.join(account, password).problem)
        assertEquals(log.all, newLog.all)
    }

    private lateinit var newLog: MemoryLog

    /** As the folders made before version 0.3.15. */
    private class OldKeys(private val crypto: Crypto) : Crypto by crypto {
        override fun newKey() = kage.crypto.x25519.X25519Identity.new().encodeToString()
    }

    @Test
    fun theKeyFromBeforeIsStrengthenedWithTheSamePassword() {
        log.write("antes")
        assertNull(Sync(log, secrets, OldKeys(world.crypto), { world.folder }, { world.time }).create(account, password).problem)
        val sync = start()
        val otherLog = MemoryLog(world.newDevice(), world::newDevice)
        val other = Sync(otherLog, Secrets(), world.crypto, { world.folder }, { world.time })
        assertNull(other.join(account, password).problem)
        assertFalse(sync.status.isKeyPostQuantum)

        val before = world.folder.files.keys.toSet()
        assertEquals(Problem.WrongPassword, sync.renewKey("otra cosa").problem)
        assertEquals(before, world.folder.files.keys)
        assertFalse(sync.status.isKeyPostQuantum)

        assertNull(sync.renewKey(password).problem)
        assertTrue(sync.status.isKeyPostQuantum)
        assertTrue(world.folder.files.keys.none { it in before }, "nothing with the old key is left")
        otherLog.write("mientras")
        assertEquals(Problem.PasswordChanged, other.sync().problem)
        assertNull(other.enterNewPassword(password).problem)
        assertTrue(other.status.isKeyPostQuantum)
        assertNull(sync.sync().problem)
        assertEquals(log.all, otherLog.all)
    }

    @Test
    fun aVersionThatDoesNotKnowTheNewKeyLosesNothingAndGoesOnOnceUpdated() {
        val old = object : Crypto by OldKeys(world.crypto) {
            override fun unlockKey(locked: ByteArray, password: String) =
                world.crypto.unlockKey(locked, password)?.also { if (isPostQuantum(it)) throw DamagedFileException("It is not a key") }
        }
        connected()
        val oldLog = MemoryLog(world.newDevice(), world::newDevice)
        val oldSecrets = Secrets()
        assertEquals(Problem.Damaged(1), Sync(oldLog, oldSecrets, old, { world.folder }, { world.time }).join(account, password).problem)

        // The same with one that was already there when the key was strengthened.
        val folder = MemoryFolder { world.time }
        assertNull(Sync(log, secrets, old, { folder }, { world.time }).create(account, password).problem)
        val before = Sync(oldLog, oldSecrets, old, { folder }, { world.time })
        assertNull(before.join(account, password).problem)
        assertNull(Sync(log, secrets, world.crypto, { folder }, { world.time }).renewKey(password).problem)
        oldLog.write("sin actualizar")
        assertEquals(Problem.PasswordChanged, before.sync().problem)
        assertEquals(Problem.Damaged(1), before.enterNewPassword(password).problem)
        val updated = Sync(oldLog, oldSecrets, world.crypto, { folder }, { world.time })
        assertEquals(Problem.PasswordChanged, updated.sync().problem)
        assertNull(updated.enterNewPassword(password).problem)
        assertNull(Sync(log, secrets, world.crypto, { folder }, { world.time }).sync().problem)
        assertEquals(log.all, oldLog.all)
    }

    @Test
    fun aPassingFailureHealsByItself() {
        connected()
        secrets.isBroken = true
        val sync = start()
        assertEquals(Problem.ConnectionLost, sync.sync().problem)
        secrets.isBroken = false
        assertNull(sync.sync().problem)
        assertEquals("ana", sync.status.account?.user)
        assertNull(sync.status.problem)
    }

    @Test
    fun whatIsWrittenBadlyIsAlsoALostConnection() {
        secrets.secret = "{"
        val sync = start()
        assertEquals(Problem.ConnectionLost, sync.status.problem)
        sync.disconnect()
        assertEquals(SyncStatus(null), sync.status)
        assertEquals(SyncStatus(null), start().status)
    }
}
