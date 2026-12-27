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

    private fun with(lock: FakeLock, test: ComposeUiTest.() -> Unit) = phone(platform = object : Platform.Bare() { override val lock = lock }) {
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
