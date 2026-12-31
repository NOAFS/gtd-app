// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class EditionTest {
    @AfterTest fun theRealOneAgain() = Edition.set(isTrial = false)

    private fun names() = listOf(Edition.name, Edition.linkScheme, Edition.taskList)

    @Test
    fun nothingIsCalledTheSameInBoth() {
        val real = names()
        // They are already in the servers and in the notes of people.
        assertEquals(listOf("Urdimbre", "urdimbre", "urdimbre-tasks"), real)
        Edition.set(isTrial = true)
        for ((one, other) in real zip names()) assertNotEquals(one, other)
    }

    @Test
    fun theOneForTryingThingsOnlyUsesFoldersOfItsOwn() {
        val folders = listOf("", "Urdimbre", "/Datos/Urdimbre/", "Urdimbre-días", "Urdimbre-debug", "Datos/Urdimbre-debug-días")
        assertEquals(folders, folders.map(Edition::allowed))
        Edition.set(isTrial = true)
        assertEquals(
            listOf("Urdimbre-debug", "Urdimbre/Urdimbre-debug", "Datos/Urdimbre/Urdimbre-debug", "Urdimbre-días/Urdimbre-debug", "Urdimbre-debug", "Datos/Urdimbre-debug-días"),
            folders.map(Edition::allowed),
        )
    }
}
