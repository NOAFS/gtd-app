// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync.android

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Tells this installation of the app from any other. The database keeps it: if on opening it is
 * not the same, the database came from a backup or from another phone, and has to go on as a new
 * device ([gtd.core.log.ChangeLog.renewDevice]).
 *
 * It mixes a number that backups leave out with the one Android gives each app on each phone, in
 * case a tool copies everything. It never leaves the phone.
 */
object Installation {
    @SuppressLint("HardwareIds")
    @Synchronized
    fun mark(context: Context): String {
        val file = File(context.noBackupFilesDir, "installation")
        if (!file.exists() || file.length() == 0L) file.writeText(UUID.randomUUID().toString())
        val phone = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        return MessageDigest.getInstance("SHA-256").digest("${file.readText()} $phone".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
