// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.Manifest.permission.MANAGE_DOCUMENTS
import android.app.Application
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import gtd.sync.Problem
import gtd.sync.SyncException
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The folder that the person chooses for the copies, as Android gives it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class PhoneFolderTest {
    /** As the one of Android for the files of the phone, but in [root]. */
    class Provider : DocumentsProvider() {
        override fun onCreate() = true
        private fun file(id: String) = if (id == "root") root else File(root, id.removePrefix("root/"))
        override fun isChildDocument(parentDocumentId: String, documentId: String) = documentId == parentDocumentId || documentId.startsWith("$parentDocumentId/")
        override fun queryRoots(projection: Array<out String>?) = MatrixCursor(arrayOf())
        private fun MatrixCursor.add(id: String, file: File) = newRow()
            .add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, if (id == "root") "Documentos" else file.name)
            .add(Document.COLUMN_MIME_TYPE, if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_SIZE, file.length()).add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
        override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor = MatrixCursor(projection).apply { add(documentId, file(documentId)) }
        override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
            val files = file(parentDocumentId).listFiles() ?: throw FileNotFoundException("There is no $parentDocumentId")
            return MatrixCursor(projection).apply { files.forEach { add("$parentDocumentId/${it.name}", it) } }
        }
        override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
            check(file("$parentDocumentId/$displayName").createNewFile())
            return "$parentDocumentId/$displayName"
        }
        override fun deleteDocument(documentId: String) { check(file(documentId).delete()) }
        override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }

    private val context = RuntimeEnvironment.getApplication()
    private val tree = DocumentsContract.buildTreeDocumentUri("files.test", "root")
    private val folder = PhoneFolder(context, tree)

    @Before fun start() {
        root.deleteRecursively()
        root.mkdirs()
        Robolectric.buildContentProvider(Provider::class.java).create(
            ProviderInfo().apply {
                authority = "files.test"
                exported = true
                grantUriPermissions = true
                readPermission = MANAGE_DOCUMENTS
                writePermission = MANAGE_DOCUMENTS
            },
        )
    }

    @Test fun filesAreWrittenReplacedAndDeleted() {
        folder.makeFolder()
        assertTrue(folder.create("a.urdimbre", byteArrayOf(1, 2, 3)))
        assertFalse(folder.create("a.urdimbre", byteArrayOf(4)))
        folder.replace("a.urdimbre", byteArrayOf(5, 6))
        assertArrayEquals(byteArrayOf(5, 6), folder.get("a.urdimbre"))
        File(root, "Fotos").mkdirs()
        assertEquals(setOf("a.urdimbre" to false, "Fotos" to true), folder.list("").map { it.name to it.isFolder }.toSet())
        folder.delete("a.urdimbre")
        folder.delete("a.urdimbre")
        folder.delete("Fotos")
        assertNull(folder.get("a.urdimbre"))
        assertEquals(listOf("Fotos"), root.list()!!.toList())
    }

    @Test fun aFolderThatIsNoLongerThereIsSaid() {
        root.deleteRecursively()
        assertEquals(Problem.AccessDenied, assertThrows(SyncException::class.java) { folder.makeFolder() }.problem)
        assertFalse(root.exists())
    }

    @Test fun onlyThePermissionInUseIsKept() {
        val other = DocumentsContract.buildTreeDocumentUri("files.test", "root/Fotos")
        assertEquals("Documentos", PhoneFolder.accept(context, tree)?.name)
        PhoneFolder.accept(context, other)
        PhoneFolder.keepOnly(context, "$tree")
        assertEquals(listOf(tree), context.contentResolver.persistedUriPermissions.map { it.uri })
        PhoneFolder.keepOnly(context, null)
        assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
    }

    private companion object {
        val root = File(System.getProperty("java.io.tmpdir"), "phone-folder-test")
    }
}
