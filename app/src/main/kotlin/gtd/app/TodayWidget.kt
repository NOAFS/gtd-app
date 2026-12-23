// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import gtd.ui.WidgetRow
import gtd.ui.t
import gtd.ui.touchWidgetRow
import gtd.ui.widgetRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

private val Background = ColorProvider(Color(0xFFF7F9F8), Color(0xFF1A211E))
private val Ink = ColorProvider(Color(0xFF17211E), Color(0xFFE2E8E5))
private val Quiet = ColorProvider(Color(0xFF56635F), Color(0xFFA3B0AB))
private val Accent = ColorProvider(Color(0xFF1D6B5B), Color(0xFF86CDB9))

/** Today on the home screen. A touch on the circle completes, and another one takes it back. */
class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { (context.applicationContext as GtdApplication).await().store }
        store.refreshDay()
        updateWhenTheDayChanges(context, store.data.settings.changeHour)
        // Reads the store inside, so that it follows its changes while it is alive.
        provideContent { Content(context, store.widgetRows()) }
    }

    @Composable
    private fun Content(context: Context, rows: List<WidgetRow>) = Column(
        GlanceModifier.fillMaxSize().background(Background).cornerRadius(20.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        val openApp = actionStartActivity(Intent(context, MainActivity::class.java))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val left = rows.count { !it.isDone }
            Text(
                if (left == 0) t("Hoy", "Today") else t("Hoy · $left", "Today · $left"),
                GlanceModifier.defaultWeight().padding(12.dp).clickable(openApp),
                TextStyle(Ink, 16.sp, FontWeight.Bold),
            )
            Icon(
                R.drawable.ic_plus, t("Capturar", "Capture"),
                actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.CAPTURE)),
            )
        }
        if (rows.isEmpty()) {
            Text(t("Nada para hoy", "Nothing for today"), GlanceModifier.fillMaxWidth().padding(12.dp).clickable(openApp), TextStyle(Quiet, 14.sp))
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(rows, { it.actionId.hashCode().toLong() }) { Line(it, openApp) }
            }
        }
    }

    @Composable
    private fun Line(row: WidgetRow, openApp: Action) =
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (row.isDone) R.drawable.ic_circle_done else R.drawable.ic_circle,
                if (row.isDone) t("Hecho: ${row.title}. Deshacer", "Done: ${row.title}. Undo") else t("Completar ${row.title}", "Complete ${row.title}"),
                if (row.needsApp) openApp
                else actionRunCallback<Touch>(actionParametersOf(ACTION to row.actionId, WAS_DONE to row.isDone)),
            )
            Column(GlanceModifier.defaultWeight().padding(vertical = 6.dp).clickable(openApp)) {
                Text(row.title, style = TextStyle(if (row.isDone) Quiet else Ink, 15.sp), maxLines = 2)
                if (row.note != null) Text(row.note!!, style = TextStyle(Quiet, 12.sp), maxLines = 1)
            }
        }

    @Composable
    private fun Icon(image: Int, description: String, onClick: Action) = Image(
        ImageProvider(image), description,
        GlanceModifier.size(48.dp).padding(12.dp).clickable(onClick),
        colorFilter = ColorFilter.tint(Accent),
    )

    class Touch : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
            withContext(Dispatchers.IO) {
                val app = context.applicationContext as GtdApplication
                app.await().store.touchWidgetRow(parameters[ACTION] ?: return@withContext, parameters[WAS_DONE] == true)
            }
    }

    companion object {
        private val ACTION = ActionParameters.Key<String>("action")
        private val WAS_DONE = ActionParameters.Key<Boolean>("wasDone")

        /** It does not wake the phone up: if it is asleep, the widget changes when it wakes. */
        private fun updateWhenTheDayChanges(context: Context, hour: Int) {
            val now = LocalDateTime.now()
            val today = now.toLocalDate().atTime(hour, 0)
            val next = (if (now < today) today else today.plusDays(1)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val intent = PendingIntent.getBroadcast(
                context, 0, Intent(context, TodayWidgetReceiver::class.java).setAction(TodayWidgetReceiver.NEW_DAY),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, next, intent)
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = TodayWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(NEW_DAY, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) (context.applicationContext as GtdApplication).updateWidget()
        super.onReceive(context, intent)
    }

    companion object {
        const val NEW_DAY = "gtd.app.NEW_DAY"
    }
}
