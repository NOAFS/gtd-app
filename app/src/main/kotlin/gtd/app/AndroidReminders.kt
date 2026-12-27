// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import gtd.core.Pending
import gtd.ui.AppStore
import gtd.ui.LINK_SCHEME
import gtd.ui.Reminders
import gtd.ui.completeFor
import gtd.ui.shortTime
import gtd.ui.t
import gtd.ui.titleOf
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime

/**
 * Reminds the person of what has a time. There is one alarm at most, for the next of them, so it
 * costs nothing while there is none.
 */
class AndroidReminders(private val context: Context, private val store: AppStore) : Reminders {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val state = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    @Composable
    override fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(RequestPermission()) { onAnswer(notifications.areNotificationsEnabled()) }
        return {
            if (SDK_INT < TIRAMISU || notifications.areNotificationsEnabled()) onAnswer(notifications.areNotificationsEnabled())
            else launcher.launch(POST_NOTIFICATIONS)
        }
    }

    override val areOnTime: Boolean get() = SDK_INT < S || alarms.canScheduleExactAlarms()

    override fun askToBeOnTime() {
        if (SDK_INT < S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w("gtd", "There is no screen to allow exact alarms", it) }
    }

    /** Gives those whose time has come, also earlier today while the phone was off, and waits for the next. */
    @Synchronized
    fun deliver() {
        store.refreshDay()
        val now = LocalDateTime.now()
        val expected = state.getString(NEXT, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        if (store.remindsHere == true && expected != null && expected <= now) {
            store.data.agenda.reminders(expected.toKotlinLocalDateTime(), now.toKotlinLocalDateTime(), store.data.settings.changeHour).forEach(::show)
        }
        schedule(now)
    }

    /** After something has changed. */
    @Synchronized
    fun update() {
        val now = LocalDateTime.now()
        val expected = state.getString(NEXT, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        // One that is about to come must not be lost.
        if (expected == null || expected > now || store.remindsHere != true) schedule(now)
        // What has been done somewhere else needs no reminder, and what has begun again has its own.
        for (shown in notifications.activeNotifications) {
            if (shown.id != ID) continue
            val day = shown.notification.extras.getString(DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (day == null || !store.data.agenda.isStillRecalled(day, store.today, shown.tag)) notifications.cancel(shown.tag, ID)
        }
    }

    private fun schedule(now: LocalDateTime) {
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java).setAction(TIME), FLAGS)
        val next = if (store.remindsHere != true) null
        else store.data.agenda.nextReminder(now.toKotlinLocalDateTime(), store.data.settings.changeHour)?.toJavaLocalDateTime()
        state.edit().putString(NEXT, next?.toString()).apply()
        if (next == null) return alarms.cancel(alarm)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (areOnTime) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
    }

    private fun show(pending: Pending) {
        val action = pending.action
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, t("Avisos", "Reminders"), NotificationManager.IMPORTANCE_HIGH),
        )
        val hasSteps = action.steps.values.any { !it.done }
        val isInToday = store.data.agenda.today(store.today).toDo(action.id) != null
        val link = Uri.parse(if (hasSteps || !isInToday) "$LINK_SCHEME://action/${action.id}" else "$LINK_SCHEME://today")
        val open = PendingIntent.getActivity(context, 0, Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java), FLAGS)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setColor(context.getColor(R.color.icon_background))
            .setContentTitle(titleOf(action, pending.variant))
            // It can come before or after its time, so it says which one it is.
            .setContentText(action.time?.takeIf { action.otherTimes.isNotEmpty() }?.let { t("Hora: ${shortTime(it)}", "Time: ${shortTime(it)}") })
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addExtras(Bundle().apply { putString(DAY, "${store.today}") })
        if (!hasSteps) {
            // What has something to note asks for it first, as in Today and in the widget.
            val done = if (action.measuresAsked.isNotEmpty()) {
                PendingIntent.getActivity(context, 0, NotingActivity.intent(context, action.id, store.today), FLAGS)
            } else {
                val intent = Intent(context, ReminderReceiver::class.java).setAction(DONE).setData(Uri.parse("$LINK_SCHEME://action/${action.id}"))
                PendingIntent.getBroadcast(context, 0, intent.putExtra(DAY, "${store.today}"), FLAGS)
            }
            builder.addAction(Notification.Action.Builder(null, t("Hecho", "Done"), done).build())
        }
        notifications.notify(action.id, ID, builder.build())
    }

    /** From the button of a reminder, with what was noted if it asked for something. */
    fun complete(actionId: String, day: LocalDate, measures: Map<String, Int> = emptyMap(), note: String = "") {
        remove(actionId)
        store.completeFor(day, actionId, measures, note)
    }

    fun remove(actionId: String) = notifications.cancel(actionId, ID)

    companion object {
        const val TIME = "gtd.app.REMINDER"
        const val DONE = "gtd.app.REMINDER_DONE"
        const val DAY = "day"
        private const val CHANNEL = "reminders"
        private const val NEXT = "next"
        private const val ID = 1
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

/** The alarm, the button of a reminder, and what makes the system forget the alarms. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as GtdApplication
        val answer = goAsync()
        thread {
            try {
                val reminders = app.await().reminders
                if (intent.action == AndroidReminders.DONE) {
                    reminders.complete(intent.data!!.lastPathSegment!!, LocalDate.parse(intent.getStringExtra(AndroidReminders.DAY)!!))
                } else reminders.deliver()
            } catch (e: Exception) {
                Log.e("gtd", "A reminder failed", e)
            } finally {
                answer.finish()
            }
        }
    }
}
