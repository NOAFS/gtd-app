// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Bundle
import gtd.core.Action
import gtd.core.GameDays
import gtd.core.Importance
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Tag
import gtd.core.forGame
import gtd.core.gameDays
import gtd.core.membersOf
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import gtd.sync.SecretStore
import gtd.sync.UnreadableSecrets
import gtd.ui.GameProblem
import gtd.ui.GameStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo
import java.security.GeneralSecurityException

/** The connection with a game: who can read, and what. The game is [FakeGame], which shares no code with the app. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class GameLinkTest {
    private val context = RuntimeEnvironment.getApplication()
    private val packages = context.packageManager
    private val today = LocalDate(2026, 3, 4)
    private var data = Snapshot().with(mapOf((Kinds.ACTION.name to "a") to Action("a", "Secreto", today, Importance.ESSENTIAL, due = today)))
    private var time = 1_772_600_000_000
    private val scope = CoroutineScope(Job() + Dispatchers.Default)

    private class Secrets : SecretStore {
        var secret: String? = null
        var fails = false
        override fun load() = if (fails) throw UnreadableSecrets() else secret
        override fun save(secret: String?) { this.secret = secret }
    }
    private val secrets = Secrets()
    private val memory = object : GameLink.Memory {
        override var text: String? = null
        override var tags = emptySet<String>()
    }

    private fun open() = GameLink(context, secrets, scope, { tags -> data.forGame(today, tags) { "Nivel ${it.ordinal}" } }, memory, { time })
    private var link = open()

    @After fun stop() = scope.cancel()

    private fun install(name: String, uid: Int, vararg certificates: String) {
        val info = PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply { packageName = name; this.uid = uid; nonLocalizedLabel = "El Poblado" }
            signingInfo = Shadow.newInstanceOf(SigningInfo::class.java).also {
                Shadow.extract<ShadowSigningInfo>(it).setSignatures(certificates.map { c -> Signature(c.encodeToByteArray()) }.toTypedArray())
            }
        }
        shadowOf(packages).installPackage(info)
        shadowOf(packages).setPackagesForUid(uid, name)
    }

    /** What reaches the link from an app, already as Android says who it is. */
    private fun gameOf(name: String, uid: Int) = FakeGame { method, extras ->
        GameApp.of(packages, name, uid)?.let { link.answer(it, method, extras) } ?: GameLink.error(GameLink.NOT_PAIRED)
    }

    private val game by lazy { install(GAME, 10_100, "game"); gameOf(GAME, 10_100) }
    private val other by lazy { install(OTHER, 10_200, "other"); gameOf(OTHER, 10_200) }

    private fun connect() {
        link.start()
        val code = game.pair()
        assertEquals(code, link.view.code)
        assertTrue(link.accept(code))
    }

    private val isDoorOpen get() =
        packages.getComponentEnabledSetting(ComponentName(context, GameProvider::class.java)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    @Test fun itIsOffUntilThePersonBegins() {
        assertFalse(isDoorOpen)
        assertEquals("not_pairing", game.pair())
        assertEquals("not_paired", game.days(30))
        assertEquals(GameStep.OFF, link.view.step)
        link.start()
        assertTrue(isDoorOpen)
        link.cancel()
        assertFalse(isDoorOpen)
        assertEquals("not_pairing", game.pair())
    }

    @Test fun theGameReadsTheDaysOnceTheCodeIsAccepted() {
        link.start()
        val code = game.pair()
        assertEquals(code, link.view.code)
        assertEquals(listOf("El Poblado", GAME), listOf(link.view.name, link.view.id))
        assertEquals("waiting", game.status())
        // The code is not enough: the person has to accept it.
        assertEquals("not_paired", game.days(30))
        assertFalse(link.accept("${(code.toInt() + 1) % 1_000_000}".padStart(6, '0')))
        assertTrue(link.accept(code))
        assertEquals("accepted", game.status())
        val expected = GameDays(
            today = today, levels = Importance.entries.map { gtd.core.GameLevel(listOf("essential", "important", "improvement")[it.ordinal], "Nivel ${it.ordinal}") },
            days = data.gameDays(today, 2).map { it.copy(updated = "2026-03-04T04:53:20Z") },
        ).text()
        assertEquals(expected, game.days(2))
        assertFalse("Secreto" in game.days(30))
        assertEquals(30, Regex("\"day\"").findAll(game.days(500)).count())
    }

    @Test fun anAppThatIsNotConnectedReadsNothing() {
        connect()
        for (ask in listOf<() -> String>({ other.days(30) }, { gameOf(OTHER, 10_200).days(1) })) assertEquals("not_paired", ask())
        assertEquals("not_pairing", other.status())
        assertEquals("not_pairing", other.pair())
        assertEquals("not_paired", other.days(30))
        // Nor do other questions give anything away.
        val asked = link.answer(GameApp.of(packages, OTHER, 10_200)!!, "anything", Bundle())
        assertEquals(setOf("version", "error"), asked.keySet())
        assertEquals("not_paired", asked.getString("error"))
        assertTrue(game.days(1).startsWith("{"))
    }

    @Test fun anotherAppWithTheSameNameButAnotherSignatureReadsNothing() {
        connect()
        install(GAME, 10_300, "impostor")
        assertEquals("not_paired", gameOf(GAME, 10_300).days(30))
        runBlocking { link.refresh() }
        assertEquals(GameProblem.ANOTHER_APP, link.view.problem)
    }

    @Test fun whoSharesItsIdentityOrHasSeveralSignaturesIsNotKnown() {
        game
        assertNull(GameApp.of(packages, OTHER, 10_100))
        shadowOf(packages).setPackagesForUid(10_100, GAME, OTHER)
        assertNull(GameApp.of(packages, GAME, 10_100))
        install(OTHER, 10_200, "one", "two")
        assertNull(GameApp.of(packages, OTHER, 10_200))
    }

    @Test fun whileOneConnectsAnotherOneWaits() {
        link.start()
        val code = game.pair()
        assertEquals("busy", other.pair())
        assertEquals("not_pairing", other.status())
        assertEquals(code, link.view.code)
        // The same one can begin again, and the code from before no longer serves.
        val again = game.pair()
        assertNotEquals(code, again)
        assertFalse(link.accept(code))
        assertTrue(link.accept(again))
    }

    @Test fun aGameThatChangesItsKeyIsRefused() {
        game
        val app = GameApp.of(packages, GAME, 10_100)!!
        link.start()
        val key = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair().public.encoded
        link.answer(app, "pair_start", Bundle().apply { putByteArray("commitment", ByteArray(32)) })
        fun finish() = link.answer(app, "pair_finish", Bundle().apply { putByteArray("key", key); putByteArray("nonce", ByteArray(16)) }).getString("error")
        assertEquals("bad_request", finish())
        // And it only has one try.
        assertEquals("not_pairing", finish())
        assertEquals(GameStep.WAITING, link.view.step)
        assertEquals("bad_request", link.answer(app, "pair_start", Bundle()).getString("error"))
    }

    @Test fun disconnectingClosesTheDoorAndDeletesTheKey() {
        connect()
        game.days(1)
        link.disconnect()
        assertFalse(isDoorOpen)
        assertNull(secrets.secret)
        assertNull(memory.text)
        assertEquals("not_paired", game.days(30))
        // Connecting again gives another key.
        connect()
        assertTrue(game.days(1).startsWith("{"))
    }

    @Test fun itIsStillConnectedAfterOpeningTheAppAgain() {
        connect()
        link = open()
        assertEquals(GameStep.CONNECTED, link.view.step)
        assertTrue(game.days(1).startsWith("{"))
        // Whoever closed the app halfway has to begin again.
        link.disconnect()
        link.start()
        link = open()
        assertEquals(GameStep.OFF, link.view.step)
        assertFalse(isDoorOpen)
    }

    @Test fun aKeyThatCannotBeReadForAMomentIsNotLost() {
        connect()
        secrets.fails = true
        link = open()
        assertEquals(GameProblem.UNREADABLE, link.view.problem)
        assertEquals("not_ready", game.days(1))
        secrets.fails = false
        assertTrue(game.days(1).startsWith("{"))
        assertNull(link.view.problem)
    }

    @Test fun onlyTheDayThatChangesSaysSo() {
        connect()
        fun updated() = Regex("\"updated\":\"([^\"]*)\"").findAll(game.days(2)).map { it.groupValues[1] }.toList()
        assertEquals(listOf("2026-03-04T04:53:20Z", "2026-03-04T04:53:20Z"), updated())
        time += 60_000
        assertEquals(listOf("2026-03-04T04:53:20Z", "2026-03-04T04:53:20Z"), updated())
        data = data.with(listOf(Record("r", "a", RecordType.DONE, today, 1)))
        link.note()
        // It says when it changed, and not when it was asked.
        time += 60_000
        assertEquals(listOf("2026-03-04T04:53:20Z", "2026-03-04T04:54:20Z"), updated())
        // Undoing is a change too, also if the clock went back.
        time -= 600_000
        data = data.with(listOf(Record("u", "a", RecordType.UNDONE, today, 2, cancels = setOf("r"))))
        assertEquals(listOf("2026-03-04T04:53:20Z", "2026-03-04T04:54:20.001Z"), updated())
    }

    @Test fun onlyTheTagsThatThePersonChoosesAreRead() {
        val (read, calm) = Tag("t-1", "Leer") to Tag("t-2", "Calma")
        fun put(vararg things: gtd.core.Entity) { data = data.with(things.associateBy { Kinds.of(it).name to it.id }) }
        put(read, calm, data.actions.getValue("a").copy(tags = membersOf("t-1", "t-2")))
        connect()
        fun updated() = Regex("\"updated\":\"([^\"]*)\"").findAll(game.days(30)).map { it.groupValues[1] }.toSet()
        fun hasTags() = "tag" in game.days(30)
        // With none, the answer is as if there were no tags.
        assertFalse(hasTags() || "Leer" in game.days(30))
        assertEquals(setOf("2026-03-04T04:53:20Z"), updated())

        time += 60_000
        link.shareTag("t-1", true)
        assertEquals(setOf("t-1"), link.view.tags)
        val shared = game.days(30)
        assertTrue("\"tags\":[{\"id\":\"t-1\",\"name\":\"Leer\"}]" in shared)
        assertTrue("\"tagCounts\":{\"t-1\":{\"planned\":1,\"done\":0}}" in shared)
        assertEquals(30, Regex("tagCounts").findAll(shared).count())
        assertFalse("Calma" in shared || "t-2" in shared)
        // All the days have changed, so the game replaces them all.
        assertEquals(setOf("2026-03-04T04:54:20Z"), updated())

        time += 60_000
        put(read.copy(name = "Lectura"))
        assertTrue("\"name\":\"Lectura\"" in game.days(1))
        assertEquals(setOf("2026-03-04T04:54:20Z"), updated())
        // It is still so after opening the app again, and who is not connected reads nothing of this either.
        link = open()
        assertEquals(setOf("t-1"), link.view.tags)
        assertEquals("not_paired", other.days(30))

        link.shareTag("t-1", false)
        assertFalse(hasTags())
        assertEquals(setOf("2026-03-04T04:55:20Z"), updated())

        link.shareTag("t-1", true)
        assertTrue(hasTags())
        data = data.with(mapOf((Kinds.TAG.name to "t-1") to null))
        assertFalse(hasTags())

        put(read)
        assertTrue(hasTags())
        // Another game begins with none.
        link.disconnect()
        connect()
        assertEquals(emptySet<String>(), link.view.tags)
        assertFalse(hasTags())
    }

    @Test fun anAnswerOnlyServesForItsQuestionAndItsKey() {
        val (key, request) = ByteArray(32) to GameCrypto.nonce()
        val sealed = GameCrypto.seal(key, "days", request, "x")
        assertEquals("x", GameCrypto.open(key, "days", request, sealed))
        assertThrows(GeneralSecurityException::class.java) { GameCrypto.open(key, "state", request, sealed) }
        assertThrows(GeneralSecurityException::class.java) { GameCrypto.open(key, "days", GameCrypto.nonce(), sealed) }
        assertThrows(GeneralSecurityException::class.java) { GameCrypto.open(ByteArray(32) { 1 }, "days", request, sealed) }
        assertThrows(GeneralSecurityException::class.java) { GameCrypto.open(key, "days", request, ByteArray(3)) }
    }

    class GameState : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?) = answer(extras!!)
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
        companion object { var answer: (Bundle) -> Bundle? = { null } }
    }

    @Test fun theGameIsReadAndItsFailuresChangeNothing() {
        fun refresh() = runBlocking { link.refresh() }.let { link.view }
        connect()
        assertEquals(GameProblem.NO_ANSWER, refresh().problem)
        val info = ProviderInfo().apply { packageName = GAME; name = GameState::class.java.name; authority = "$GAME.urdimbre"; applicationInfo = packages.getApplicationInfo(GAME, 0) }
        shadowOf(packages).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(GameState::class.java).create(info)
        GameState.answer = { game.state(it, """{"format":"urdimbre game state 1","hero":{"name":"Ana","level":3},"village":{"buildings":4}}""") }
        assertNull(refresh().problem)
        assertEquals(3, link.view.state!!.hero!!.level)
        assertEquals(4, link.view.state!!.village!!.buildings)

        for (bad in listOf<(Bundle) -> Bundle?>({ null }, { Bundle() }, { throw IllegalStateException() }, { game.state(it, "[") }, { Bundle().apply { putByteArray("data", ByteArray(99)) } })) {
            GameState.answer = bad
            assertEquals(GameProblem.NO_ANSWER, refresh().problem)
            // The last that was known stays.
            assertEquals(3, link.view.state!!.hero!!.level)
        }
        GameState.answer = { GameLink.error("not_paired") }
        assertEquals(GameProblem.DISCONNECTED, refresh().problem)
        shadowOf(packages).removePackage(GAME)
        assertEquals(GameProblem.NOT_INSTALLED, refresh().problem)
        assertEquals(GameStep.CONNECTED, link.view.step)
    }

    private companion object {
        const val GAME = "org.example.village"
        const val OTHER = "org.example.other"
    }
}
