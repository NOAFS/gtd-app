// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import gtd.sync.Problem
import gtd.sync.Sync
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeoutException

/** When to synchronise without anybody asking, while the program is open. */
class Background(
    private val sync: Sync,
    /** The last change made on this computer. */
    private val lastOwn: () -> Long?,
    private val now: () -> Long = System::currentTimeMillis,
    private val afterChange: Long = 5_000,
    private val retry: Long = 60_000,
    private val periodic: Long = 10 * 60_000,
    private val always: () -> Unit = {},
    /** After synchronising without problems, on the same thread. */
    private val afterwards: () -> Unit = {},
) {
    private val thread = ScheduledThreadPoolExecutor(1) { Thread(it, "sync").apply { isDaemon = true } }.apply {
        // Once it finishes, what was planned for later does not have to be waited for.
        executeExistingDelayedTasksAfterShutdownPolicy = false
    }
    private var next: ScheduledFuture<*>? = null
    private var failures = 0

    /** The last own change that is known to be in the folder. */
    @Volatile private var sent: Long? = null

    /** After a change. It waits a little, so that several in a row go up together. */
    fun changed() {
        // What comes from other devices does not have to go back.
        if (sync.status.isOn && lastOwn() != sent) plan(afterChange)
    }

    /** Once, when the program opens. From then on there is always a next time. */
    fun start() = plan(0)

    /** When the person comes back to the window, to see what the phone has done. */
    fun opened() {
        // Reading the access again may make the keyring ask for its password. Whoever closes that
        // question comes back to the window, and it would be asked for ever.
        if (sync.status.problem == Problem.ConnectionLost) return
        val last = sync.status.lastSuccess
        val isFresh = sync.status.problem == null && last != null && now() - last in 0 until FRESH
        if (!isFresh) plan(0)
    }

    @Synchronized
    private fun plan(delay: Long) {
        if (thread.isShutdown) return
        next?.cancel(false)
        next = thread.schedule(::work, delay, MILLISECONDS)
    }

    private fun work() {
        val problem = try {
            always()
            synchronise()
        } catch (e: Exception) {
            // A bug must not stop the following ones, but it has to leave a trace.
            println("Synchronising failed: ${e.stackTraceToString()}")
            null
        }
        val isPassing = problem == Problem.Offline || problem == Problem.ServerBusy || problem is Problem.ServerError
        failures = if (isPassing) failures + 1 else 0
        val hasMore = sync.status.isOn && problem == null && lastOwn() != sent
        plan(
            when {
                isPassing -> minOf(retry shl (failures - 1).coerceAtMost(10), periodic)
                hasMore -> afterChange
                else -> periodic
            },
        )
    }

    private fun synchronise(): Problem? {
        if (!sync.status.isOn) return null
        val own = lastOwn()
        val problem = sync.sync().problem
        if (problem == null) {
            sent = own
            afterwards()
        }
        return problem
    }

    /** Brings what the other devices have done, but without waiting more than [limit] milliseconds. */
    fun bring(limit: Long) {
        if (!sync.status.isOn) return
        try {
            thread.submit { synchronise() }.get(limit, MILLISECONDS)
        } catch (_: TimeoutException) {
            // It goes on by itself, and what it brings is seen later.
        } catch (e: java.util.concurrent.ExecutionException) {
            println("Synchronising failed: ${e.cause}")
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // The program is closing.
        }
    }

    /** After [finish], waits for what was still waiting for the network. False if it goes on after [limit] milliseconds. */
    fun hasEnded(limit: Long) = thread.awaitTermination(limit, MILLISECONDS)

    /** Sends what is left, but without making the person wait more than [limit] milliseconds. */
    fun finish(limit: Long) {
        synchronized(this) { next?.cancel(false) }
        val last = thread.submit { if (sync.status.isOn && lastOwn() != sent) synchronise() }
        try {
            last.get(limit, MILLISECONDS)
        } catch (_: TimeoutException) {
            println("There was no time to send the last changes. They go the next time.")
        } catch (e: java.util.concurrent.ExecutionException) {
            println("The last changes could not be sent: ${e.cause}")
        }
        thread.shutdown()
    }

    private companion object {
        const val FRESH = 60_000L
    }
}
