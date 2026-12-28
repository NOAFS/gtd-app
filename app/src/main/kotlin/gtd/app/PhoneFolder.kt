// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import gtd.sync.CopyPlace
import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import java.io.IOException

/**
 * The folder that the person chose, through the screen of Android, for the app to leave files in it. It can be of the
 * phone, of a card or of another app. The app has no permission for anything else. It only has files, without folders inside.
 */
class PhoneFolder(private val context: Context, private val tree: Uri) : RemoteFolder {
    private val resolver = context.contentResolver
    private val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override val serverTime: Long? = null

    private class Entry(val id: String, val file: RemoteFile)

    private fun entries(): List<Entry> = trying {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(children, columns, null, null) ?: throw SyncException(Problem.AccessDenied)
        cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val isFolder = it.getString(2) == Document.MIME_TYPE_DIR
                    add(Entry(it.getString(0), RemoteFile(it.getString(1).orEmpty(), isFolder, it.getLong(3), it.getLong(4).takeIf { time -> time > 0 })))
                }
            }
        }
    }

    private fun find(name: String): Uri? =
        entries().firstOrNull { it.file.name == name && !it.file.isFolder }?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.id) }

    override fun list(path: String): List<RemoteFile> {
        require(path.isEmpty())
        return entries().map { it.file }
    }

    override fun get(path: String): ByteArray? = find(path)?.let { file -> trying { resolver.openInputStream(file)?.use { it.readBytes() } } }

    override fun create(path: String, bytes: ByteArray): Boolean {
        if (find(path) != null) return false
        trying {
            val file = DocumentsContract.createDocument(resolver, folder, "application/octet-stream", path) ?: throw SyncException(Problem.AccessDenied)
            try {
                (resolver.openOutputStream(file, "wt") ?: throw SyncException(Problem.AccessDenied)).use { it.write(bytes) }
            } catch (e: Exception) {
                // Half a copy is of no use, and it takes space.
                runCatching { DocumentsContract.deleteDocument(resolver, file) }
                throw e
            }
        }
        return true
    }

    override fun delete(path: String) {
        find(path)?.let { trying { DocumentsContract.deleteDocument(resolver, it) } }
    }

    /** The person made it. If it is no longer there, only the person can choose another one. */
    override fun makeFolder(path: String) {
        require(path.isEmpty())
        entries()
    }

    override fun deleteIfEmpty() = Unit

    private fun <T> trying(work: () -> T): T = try {
        work()
    } catch (e: SyncException) {
        throw e
    } catch (e: Exception) {
        Log.e("gtd", "The folder does not answer", e)
        throw SyncException(problemOf(e), e)
    }

    private fun problemOf(e: Exception): Problem {
        val isFull = generateSequence<Throwable>(e) { it.cause }.take(20).any { it is ErrnoException && it.errno in setOf(OsConstants.ENOSPC, OsConstants.EDQUOT) }
        return when {
            isFull -> Problem.NoSpace
            // What the system says when the folder, the card or the permission is no longer there.
            e is SecurityException || e is IOException || e is IllegalArgumentException || e is UnsupportedOperationException || e is IllegalStateException -> Problem.AccessDenied
            else -> Problem.PhoneFailed(e.javaClass.simpleName)
        }
    }

    companion object {
        private const val BOTH = FLAG_GRANT_READ_URI_PERMISSION or FLAG_GRANT_WRITE_URI_PERMISSION

        /** Keeps the permission for the folder just chosen, also after restarting. Null if whoever has the folder does not allow it. */
        fun accept(context: Context, tree: Uri): CopyPlace.Device? = try {
            context.contentResolver.takePersistableUriPermission(tree, BOTH)
            CopyPlace.Device(tree.toString(), nameOf(context, tree))
        } catch (e: SecurityException) {
            Log.e("gtd", "The folder cannot be kept", e)
            null
        }

        private fun nameOf(context: Context, tree: Uri): String {
            val id = DocumentsContract.getTreeDocumentId(tree)
            val shown = runCatching {
                context.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            return shown?.takeIf { it.isNotBlank() } ?: id
        }

        /** Gives back the permission for the folders that are no longer used. [id] is the one in use, if any. */
        fun keepOnly(context: Context, id: String?) {
            for (one in context.contentResolver.persistedUriPermissions.toList()) {
                if ("${one.uri}" != id) runCatching { context.contentResolver.releasePersistableUriPermission(one.uri, BOTH) }
            }
        }
    }
}
