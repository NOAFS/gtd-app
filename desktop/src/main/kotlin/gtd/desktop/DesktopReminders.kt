// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Pending
import gtd.ui.AppStore
import gtd.ui.Noting
import gtd.ui.Reminders
import gtd.ui.completeFor
import gtd.ui.notingFor
import gtd.ui.shortTime
import gtd.ui.t
import gtd.ui.titleOf
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime

/**
 * Reminds the person of what has a time while the program is open, also if its window is minimised. What
 * came before it was opened is not repeated: it is in Today, in front of the person.
 */
class DesktopReminders(
    private val store: AppStore,
    private val notices: Notices,
    private val now: () -> LocalDateTime = LocalDateTime::now,
    /** Brings what the other devices have done, to not remind of something that is already done. */
    private val bring: () -> Unit = {},
) : Reminders, AutoCloseable {
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "reminders").apply { isDaemon = true } }
    private var next: ScheduledFuture<*>? = null
    private val isWaiting = AtomicBoolean()

    /** Until when it has already been looked at. */
    private var seen = now()

    /** Those that are on the screen, with their day. */
    private val shown = HashMap<String, LocalDate>()

    /** What to open in the window, because somebody touched its reminder. The window sets it to null. */
    var wanted by mutableStateOf<Wanted?>(null)

    sealed interface Wanted {
        data object Window : Wanted
        data object Today : Wanted
        class Action(val id: String) : Wanted
    }

    /** What the button of a reminder has to ask for before completing something. */
    var noting by mutableStateOf<Noting?>(null)

    /** What was known the last time, because asking the system takes a moment. */
    private var isPossible by mutableStateOf(true)

    private fun check() = work { isPossible = notices.isPossible }

    init {
        check()
        notices.onOpen = { id -> work { open(id) } }
        notices.onDone = { id -> work { complete(id) } }
    }

    /** After something has changed. Several changes in a row are looked at once. */
    fun update() {
        if (isWaiting.compareAndSet(false, true)) work {
            isWaiting.set(false)
            look()
        }
    }

    private fun work(what: () -> Unit) {
        try {
            thread.execute { trying(what) }
        } catch (_: RejectedExecutionException) {
            // The program is closing.
        }
    }

    /** A bug must not stop the following ones, but it has to leave a trace. */
    private fun trying(what: () -> Unit) = try {
        what()
    } catch (e: Exception) {
        println("A reminder failed: ${e.stackTraceToString()}")
    }

    private fun look() {
        val time = now()
        store.refreshDay()
        val isOn = store.remindsHere == true
        if (isOn && due(time).isNotEmpty()) {
            bring()
            due(time).forEach(::show)
        }
        // Also if the clock goes back.
        seen = time
        for (id in shown.filter { (id, day) -> !isOn || !store.data.agenda.isStillRecalled(day, store.today, id) }.keys) hide(id)
        plan(time, isOn)
    }

    private fun due(time: LocalDateTime): List<Pending> =
        if (time <= seen) emptyList()
        else store.data.agenda.reminders(seen.plusNanos(1).toKotlinLocalDateTime(), time.toKotlinLocalDateTime(), store.data.settings.changeHour)

    private fun plan(time: LocalDateTime, isOn: Boolean) {
        next?.cancel(false)
        if (!isOn) return
        val at = store.data.agenda.nextReminder(time.toKotlinLocalDateTime(), store.data.settings.changeHour)?.toJavaLocalDateTime() ?: return
        // The clock can change, and the computer sleep, so it is looked at from time to time.
        val wait = Duration.between(now(), at).toMillis().coerceIn(0, LONGEST) + 1
        next = try {
            thread.schedule({ trying(::look) }, wait, MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            null
        }
    }

    private fun show(pending: Pending) {
        val action = pending.action
        shown[action.id] = store.today
        // It can come before or after its time, so it says which one it is.
        val time = action.time?.takeIf { action.otherTimes.isNotEmpty() }?.let { t("Hora: ${shortTime(it)}", "Time: ${shortTime(it)}") }
        notices.show(action.id, titleOf(action, pending.variant), time, canBeDone = action.steps.values.all { it.done })
    }

    private fun hide(id: String) {
        shown -= id
        notices.hide(id)
    }

    private fun open(id: String) {
        hide(id)
        val hasSteps = store.data.actions[id]?.steps?.values?.any { !it.done } == true
        store.refreshDay()
        // Before its last day, what has one is not in Today yet.
        val isInToday = store.data.agenda.today(store.today).toDo(id) != null
        wanted = if (hasSteps || !isInToday) Wanted.Action(id) else Wanted.Today
    }

    private fun complete(id: String) {
        val day = shown[id] ?: return
        hide(id)
        if (store.data.actions[id]?.measuresAsked.isNullOrEmpty()) return store.completeFor(day, id)
        // What has something to note asks for it first, as in Today.
        noting = store.notingFor(day, id) { measures, note -> store.completeFor(day, id, measures, note) } ?: return
        wanted = Wanted.Window
    }

    @Composable
    override fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit = {
        onAnswer(isPossible)
        // It may have been installed or started meanwhile.
        check()
    }

    override val areOnTime get() = true
    override fun askToBeOnTime() = Unit

    override val whenNotAllowed
        get() = t("Este sistema no tiene un servicio de notificaciones, así que no puede avisarte.", "This system has no notification service, so it cannot remind you.")

    override val limits
        get() = (if (isPossible) "" else "$whenNotAllowed ") + t(
            "Solo avisa mientras Urdimbre está abierto, aunque esté minimizado. Si también avisa tu teléfono, llegarán los dos avisos, salvo que ya lo hayas hecho.",
            "It only reminds you while Urdimbre is open, even if it is minimised. If your phone does too, both reminders will come, unless you have already done it.",
        )

    /** Those on the screen go too, because nobody would answer their buttons. */
    override fun close() {
        thread.shutdownNow()
        runCatching { thread.awaitTermination(1_000, MILLISECONDS) }
        notices.close()
    }

    private companion object {
        const val LONGEST = 30_000L
    }
}
