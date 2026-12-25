// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync.android

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import gtd.sync.Problem
import gtd.sync.Sync
import java.util.concurrent.TimeUnit

/** The app's Application implements it, so that the background uses the same [Sync] as the screens. */
interface SyncHost {
    val sync: Sync

    /** What else goes to the server, in the background and after synchronising without problems. */
    fun afterSync() = Unit
}

/**
 * When to synchronise without anybody asking. It does not use Google services: WorkManager relies
 * on the system itself, which chooses the exact moment and waits until there is a connection.
 */
object Background {
    private const val CHANGE = "sync-change"
    private const val PERIODIC = "sync-periodic"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** After connecting the folder, and each time the app starts with it connected. */
    fun start(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** After a change. It waits a little, so that several in a row go up together. */
    fun changed(context: Context) = once(context, delaySeconds = 20, ExistingWorkPolicy.REPLACE)

    /**
     * When opening the app, to see what the other phone has done. It replaces a retry that could
     * still be hours away.
     */
    fun opened(context: Context) = once(context, delaySeconds = 0, ExistingWorkPolicy.REPLACE)

    /** After disconnecting the folder. */
    fun stop(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(CHANGE)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    private fun once(context: Context, delaySeconds: Long, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(CHANGE, policy, request)
    }
}

class SyncWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        val host = applicationContext as SyncHost
        val sync = host.sync
        if (!sync.status.isOn) return Result.success()
        return try {
            val problem = sync.sync().problem
            if (problem == null) host.afterSync()
            when (problem) {
                Problem.Offline, Problem.ServerBusy, is Problem.ServerError -> Result.retry()
                // The rest is not solved by insisting. It is shown in the settings.
                else -> Result.success()
            }
        } catch (e: Exception) {
            // A bug must not close the app from the background, but it has to leave a trace.
            Log.e("gtd-sync", "Synchronising failed", e)
            Result.failure()
        } catch (e: OutOfMemoryError) {
            Log.e("gtd-sync", "Synchronising needs too much memory", e)
            Result.failure()
        }
    }
}
