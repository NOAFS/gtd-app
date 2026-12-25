// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.R
import android.os.Build.VERSION_CODES.S
import gtd.ui.Closing
import gtd.ui.describeTombstone
import gtd.ui.t
import java.io.File

/**
 * Why the app has closed by itself, or what failed without closing it. It stays on the phone: the
 * person sees it in the settings and can copy it. It says where in the code, never what the message
 * of the error was, because that could have something of theirs.
 */
object Closings {
    private const val KEPT = 10
    private const val SAME = 15_000L
    private const val MAX_DEPTH = 6
    private const val MAX_FRAMES = 40

    private fun folder(context: Context) = File(context.noBackupFilesDir, "closings")

    fun watch(context: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            note(context, error)
            before?.uncaughtException(thread, error)
        }
        // The system gives it back with the reason, which may be read with a later version installed.
        if (SDK_INT >= R) runCatching { context.getSystemService(ActivityManager::class.java).setProcessStateSummary(version(context).encodeToByteArray()) }
    }

    fun note(context: Context, error: Throwable) {
        // Writing down a failure must not become another one.
        runCatching {
            val folder = folder(context).apply { mkdirs() }
            File(folder, "${System.currentTimeMillis()}.txt").writeText("${version(context)}\n${describe(error)}")
            folder.listFiles().orEmpty().sortedByDescending { it.name }.drop(KEPT).forEach { it.delete() }
        }
    }

    private fun version(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    private fun describe(error: Throwable): String = generateSequence(error) { it.cause }.take(MAX_DEPTH).joinToString("\n") { e ->
        "${e.javaClass.name}\n" + e.stackTrace.take(MAX_FRAMES).joinToString("\n") { "  $it" }
    }

    /** The latest first. */
    fun read(context: Context): List<Closing> {
        val noted = folder(context).listFiles().orEmpty().mapNotNull { file ->
            val time = file.nameWithoutExtension.toLongOrNull() ?: return@mapNotNull null
            time to runCatching { file.readText() }.getOrDefault("")
        }
        val bySystem = if (SDK_INT >= R) fromSystem(context) else emptyList()
        // The system also knows of those that were noted here.
        val own = noted.map { (time, text) ->
            val closed = bySystem.firstOrNull { it.time - time in -SAME..SAME }
            Closing(time, closed?.what ?: t("Falló algo, pero la app siguió abierta", "Something failed, but the app stayed open"), text)
        }
        return (own + bySystem.filter { b -> noted.none { (time) -> b.time - time in -SAME..SAME } }).sortedByDescending { it.time }
    }

    @androidx.annotation.RequiresApi(R)
    private fun fromSystem(context: Context): List<Closing> {
        val manager = context.getSystemService(ActivityManager::class.java)
        return runCatching { manager.getHistoricalProcessExitReasons(null, 0, 0) }.getOrDefault(emptyList()).mapNotNull { info ->
            val what = when (info.reason) {
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> t("La app falló", "The app failed")
                ApplicationExitInfo.REASON_CRASH_NATIVE -> t("Falló una pieza interna de la app", "An inner part of the app failed")
                ApplicationExitInfo.REASON_ANR -> t("La app dejó de responder", "The app stopped responding")
                ApplicationExitInfo.REASON_LOW_MEMORY -> t("Android necesitaba memoria. Es normal si no la estabas usando", "Android needed memory. It is normal if you were not using it")
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> t("Android la cerró por gastar demasiado", "Android closed it for using too much")
                ApplicationExitInfo.REASON_SIGNALED -> t("Android la cerró sin decir por qué", "Android closed it without saying why")
                else -> return@mapNotNull null
            }
            val version = info.processStateSummary?.decodeToString()?.let { "$it\n" }.orEmpty()
            val where = if (SDK_INT >= S && info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) "\n${whereItFailed(info)}" else ""
            Closing(info.timestamp, what, "$version${info.reason}/${info.status}/${info.importance}$where")
        }
    }

    /** The system keeps it for a while, and then only the reason is left. */
    @androidx.annotation.RequiresApi(S)
    private fun whereItFailed(info: ApplicationExitInfo) = try {
        info.traceInputStream?.use { describeTombstone(it.readBytes()) } ?: t("Android ya no guarda el detalle", "Android no longer keeps the detail")
    } catch (e: Exception) {
        // The system may have deleted it in the meantime.
        e.javaClass.name
    }
}
