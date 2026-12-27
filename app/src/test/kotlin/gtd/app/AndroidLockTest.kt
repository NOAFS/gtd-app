// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.Application
import android.app.KeyguardManager
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The door in front of the app: when it closes, and what opens it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class AndroidLockTest {
    private val context = RuntimeEnvironment.getApplication()
    private var time = 0L

    /** As when Android starts the app. */
    private fun lock() = AndroidLock(context) { time }

    private fun AndroidLock.away(millis: Long) {
        leave()
        time += millis
        comeBack()
    }

    @Test fun nothingIsAskedForUntilThePersonSetsIt() = runBlocking {
        val lock = lock()
        assertFalse(lock.isOn || lock.isClosed)
        lock.away(3_600_000)
        assertFalse(lock.isClosed)
        assertTrue(lock.change("4821"))
        assertTrue(lock.isOn && lock.isNumber)
        assertFalse("the app stays open for who has just set it", lock.isClosed)
        assertFalse("4821" in File(context.noBackupFilesDir, "start.lock").readText())
        assertTrue(lock().isClosed)
        assertTrue(lock.change(null))
        assertFalse(lock().run { isOn || isClosed })
    }

    @Test fun itClosesAfterAMinuteAway() = runBlocking {
        val lock = lock()
        lock.change("cuatro palabras")
        assertFalse(lock.isNumber)
        lock.away(59_000)
        assertFalse(lock.isClosed)
        // Choosing a file, or accepting in the browser.
        lock.waitForAnswer()
        lock.away(5 * 60_000)
        assertFalse(lock.isClosed)
        lock.away(61_000)
        assertTrue(lock.isClosed)
        assertFalse(lock.isRight("cuatro"))
        assertTrue(lock.isRight("cuatro palabras"))
        lock.open()
        assertFalse(lock.isClosed)
    }

    @Test fun afterFiveMistakesItMakesOneWait() = runBlocking {
        lock().change("4821")
        var lock = lock()
        repeat(4) { assertFalse(lock.isRight("000$it")) }
        assertEquals(0, lock.wait)
        assertFalse(lock.isRight("0004"))
        assertEquals(30, lock.wait)
        assertFalse("not even the right one", lock.isRight("4821"))
        // Closing the app by force does not save the wait.
        lock = lock()
        assertEquals(30, lock.wait)
        lock.countDown()
        assertTrue(lock.isRight("4821"))
        assertEquals(0, lock().wait)
    }

    @Test fun theLockOfThePhoneIsOnlyOfferedIfThereIsOne() = runBlocking {
        val lock = lock()
        lock.change("4821")
        assertNull(lock.phone)
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        assertNotNull(lock.phone)
        assertTrue(lock.phone!!.isAllowed)
        lock.phone!!.allow(false)
        assertFalse(lock().phone!!.isAllowed)
        assertTrue(lock().isRight("4821"))
    }
}
