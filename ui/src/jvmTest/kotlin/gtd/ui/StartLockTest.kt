// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class StartLockTest : PhoneTest() {
    private class FakeLock(override val recoveryKey: String?) : StartLock {
        var password by mutableStateOf<String?>(null)
        override val isOn get() = password != null
        override suspend fun isRight(password: String) = password == this.password
        override suspend fun change(password: String?): Boolean { this.password = password; return true }
        override val whatItDoes = "Para esto"
        override val ifForgotten = "Así"
    }

    private class FakeChoices(private val paper: String = "AAAA-BBBB") : StartLock, LockChoices {
        var password by mutableStateOf<String?>(null)
        override val isOn get() = password != null
        override suspend fun isRight(password: String) = password == this.password
        override suspend fun change(password: String?): Boolean { this.password = password; if (password == null) isPasswordAlone = false; return true }
        override val whatItDoes = "Para esto"
        override val ifForgotten = "Así"
        override val recoveryKey get() = if (hasRecovery) paper else null
        override val choices get() = this
        override var isPasswordAlone by mutableStateOf(false)
        override val canBeAlone = true
        override val system = "Windows"
        override fun isEnoughAlone(password: String) = password.length >= 12
        override suspend fun leaveAlone(yes: Boolean, password: String): Boolean { this.password = password; isPasswordAlone = yes; return true }
        override var hasRecovery by mutableStateOf(true)
        var renewedWith: String? = "nada"
        override suspend fun allowRecovery(yes: Boolean, password: String?): Boolean { if (!yes) renewedWith = password; hasRecovery = yes; return true }
    }

    @Test fun thePasswordIsOnlyEnoughIfItIsLong() {
        val lock = FakeChoices()
        with(lock) {
            onNodeWithText("Pedir también la llave del sistema").assertDoesNotExist()
            lock.password = "1234"
            waitForIdle()
            touch("Pedir también la llave del sistema")
            onNodeWithText("sin límite", substring = true).assertExists()
            shot("lock-alone")
            touch("Cancelar")
            assertEquals(false, lock.isPasswordAlone)
            touch("Pedir también la llave del sistema")
            touch("Seguir")
            type("1234")
            type("corta")
            assertEquals(false, lock.isPasswordAlone)
            type(" y ahora larga")
            assertEquals("corta y ahora larga" to true, lock.password to lock.isPasswordAlone)
            shot("lock-is-alone")
            touch("Cambiar")
            type("corta y ahora larga")
            type("4821")
            assertEquals("corta y ahora larga", lock.password)
            touch("Cancelar")
            touch("Pedir también la llave del sistema")
            touch("Seguir")
            type("corta y ahora larga")
            assertEquals("corta y ahora larga" to false, lock.password to lock.isPasswordAlone)
            // One that is already long does not have to be changed.
            touch("Pedir también la llave del sistema")
            touch("Seguir")
            type("corta y ahora larga")
            assertEquals("corta y ahora larga" to true, lock.password to lock.isPasswordAlone)
        }
    }

    @Test fun theRecoveryKeyCanBeTakenAwayAndWantedAgain() {
        val lock = FakeChoices()
        with(lock) {
            lock.password = "1234"
            waitForIdle()
            touch("Tener una clave de recuperación")
            onNodeWithText("Si olvidas la contraseña, solo podrás", substring = true).assertExists()
            shot("lock-no-recovery")
            touch("Quitarla")
            assertEquals(true, lock.hasRecovery)
            type("1234")
            assertEquals("1234" to false, lock.renewedWith to lock.hasRecovery)
            onNodeWithText("Ver la clave de recuperación").assertDoesNotExist()
            touch("Tener una clave de recuperación")
            touch("Seguir")
            type("1234")
            onNodeWithText("AAAA-BBBB").assertExists()
            touch("Ya la tengo")
            lock.password = null
            waitForIdle()
            // Without a password there is nothing to ask for.
            touch("Tener una clave de recuperación")
            onNodeWithText("Si Windows pierde", substring = true).assertExists()
            touch("Quitarla")
            waitForIdle()
            assertEquals(null to false, lock.renewedWith to lock.hasRecovery)
        }
    }

    private fun with(lock: StartLock, test: ComposeUiTest.() -> Unit) = phone(platform = object : Platform.Bare() { override val lock = lock }) {
        nav.open(Route.SettingsOf(SettingsPart.DATA))
        onNodeWithText("Contraseña o PIN al abrir").performScrollTo()
        touch("Contraseña o PIN al abrir")
        test()
    }

    private fun ComposeUiTest.type(text: String) {
        onNode(hasSetTextAction()).performTextInput(text)
        onNode(hasSetTextAction()).performImeAction()
        waitForIdle()
    }

    @Test fun itIsSetChangedAndTakenAwayOnlyKnowingIt() {
        val lock = FakeLock("AAAA-BBBB")
        with(lock) {
            shot("lock-off")
            touch("Poner una contraseña o un PIN")
            type("123")
            assertNull(lock.password, "too short")
            type("4")
            assertEquals("1234", lock.password)
            onNodeWithText("AAAA-BBBB").assertExists()
            shot("lock-recovery")
            touch("Ya la tengo")
            shot("lock-on")
            touch("Cambiar")
            type("9999")
            onNodeWithText("No es esa.").assertExists()
            type("1234".also { waitForIdle() })
            assertEquals("1234", lock.password)
            touch("Cancelar")
            touch("Cambiar")
            type("1234")
            type("otra cosa")
            assertEquals("otra cosa", lock.password)
            touch("Ver la clave de recuperación")
            onNodeWithText("AAAA-BBBB").assertDoesNotExist()
            type("otra cosa")
            touch("Ya la tengo")
            touch("Quitar")
            type("otra cosa")
            assertNull(lock.password)
        }
    }

    @Test fun whereTheDataDoNotDependOnItThereIsNoKeyToKeep() = with(FakeLock(null)) {
        touch("Poner una contraseña o un PIN")
        type("1234")
        onNodeWithText("Clave de recuperación").assertDoesNotExist()
        onNodeWithText("Ver la clave de recuperación").assertDoesNotExist()
    }
}
