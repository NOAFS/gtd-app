// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.core.Action
import gtd.sync.CopyPlace
import gtd.sync.CopyPlan
import gtd.sync.Problem
import gtd.sync.SecretStore
import gtd.sync.SyncException
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** The copies that go to a folder of the computer. */
class ComputerFolderTest {
    private val root = Files.createTempDirectory("folder").toFile()
    private val disk = File(root, "disk").apply { mkdirs() }

    @AfterTest fun clean() {
        root.deleteRecursively()
    }

    private object NoSecrets : SecretStore {
        override fun load(): String? = null
        override fun save(secret: String?) = Unit
    }

    @Test fun `files are written whole, replaced and deleted`() {
        val folder = ComputerFolder(disk)
        folder.makeFolder()
        assertTrue(folder.create("a", byteArrayOf(1)))
        assertEquals(false, folder.create("a", byteArrayOf(2)))
        folder.replace("a", byteArrayOf(3))
        assertEquals(listOf<Byte>(3), folder.get("a")?.toList())
        assertEquals(listOf("a"), folder.list().map { it.name })
        folder.delete("a")
        folder.delete("a")
        assertNull(folder.get("a"))
        assertFailsWith<IllegalArgumentException> { folder.replace("../a", byteArrayOf(1)) }
    }

    @Test fun `a disk that is not connected is not made up`() {
        val folder = ComputerFolder(File(root, "gone"))
        assertEquals(Problem.AccessDenied, assertFailsWith<SyncException> { folder.makeFolder() }.problem)
        assertEquals(Problem.AccessDenied, assertFailsWith<SyncException> { folder.replace("a", byteArrayOf(1)) }.problem)
        assertEquals(false, File(root, "gone").exists())
    }

    @Test fun `the program leaves a copy that another computer can open`() = runBlocking {
        val here = Program(Home(File(root, "here").apply { mkdirs() }), NoSecrets)
        here.store.save(Action("a", "Regar", LocalDate(2026, 12, 28)))
        assertNull(here.outside.turnOn(CopyPlan(CopyPlace.Device(disk.path, "disk")), "una clave de prueba"))
        here.close()
        val copy = disk.listFiles()!!.single()
        val there = Program(Home(File(root, "there").apply { mkdirs() }), NoSecrets)
        assertEquals(Problem.WrongPassword, there.sync.readCopy("otra clave", copy.readBytes()).problem)
        assertNull(there.sync.readCopy("una clave de prueba", copy.readBytes()).problem)
        assertEquals("Regar", there.store.db.snapshot.actions["a"]?.name)
        // It is each device that decides.
        assertNull(there.outside.view.plan)
        there.close()
    }
}
