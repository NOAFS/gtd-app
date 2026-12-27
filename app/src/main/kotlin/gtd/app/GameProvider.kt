// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log

/**
 * The door for the game, explained in docs/game.md. Android does not let anybody call it until the
 * person begins to connect one, and after that it answers only the one that the person accepted.
 * It has no address from which anything could be read or changed: there is only [call].
 */
class GameProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle = try {
        val app = context!!.applicationContext as GtdApplication
        // The name is only what the caller says, and Android checks that it is true.
        val caller = callingPackage?.let { GameApp.of(app.packageManager, it, Binder.getCallingUid()) }?.takeIf { it.name != app.packageName }
        if (caller == null) GameLink.error(GameLink.NOT_PAIRED)
        else app.await(WAIT_SECONDS)?.game?.answer(caller, method, extras ?: Bundle()) ?: GameLink.error(GameLink.NOT_READY)
    } catch (e: Exception) {
        // Without the message, which could have something of the data.
        Log.w("gtd", "The game could not be answered: ${e.javaClass.simpleName}")
        GameLink.error(GameLink.FAILED)
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    private companion object {
        const val WAIT_SECONDS = 8L
    }
}
