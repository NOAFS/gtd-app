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
import androidx.glance.appwidget.GlanceAppWidgetManager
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
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import gtd.ui.PhoneColors
import gtd.ui.WidgetColors
import gtd.ui.WidgetGroup
import gtd.ui.WidgetLook
import gtd.ui.WidgetRow
import gtd.ui.colors
import gtd.ui.t
import gtd.ui.touchWidgetRow
import gtd.ui.widgetGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

/** The colours of a widget, which the home screen chooses by whether the phone is dark. */
private class Palette(look: WidgetLook, phone: PhoneColors) {
    private val light = look.colors(isDark = false, phone)
    private val dark = look.colors(isDark = true, phone)
    private fun of(color: WidgetColors.() -> Color) = ColorProvider(light.color(), dark.color())
    val background = of { background }
    val ink = of { ink }
    val quiet = of { quiet }
    val accent = of { accent }
    val line = of { line }
}

/** Today on the home screen. A touch on the circle completes, and another one takes it back. */
class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = withContext(Dispatchers.IO) { (context.applicationContext as GtdApplication).await().store }
        store.refreshDay()
        updateWhenTheDayChanges(context, store.data.settings.changeHour)
        val widgets = (context.applicationContext as GtdApplication).widgets
        withContext(Dispatchers.IO) { widgets.refresh() }
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(id)
        // Reads the store inside, so that it follows its changes while it is alive.
        provideContent {
            val look = widgets.of(widget)
            Content(context, look, Palette(look, widgets.phoneColors), store.widgetGroups())
        }
    }

    @Composable
    private fun Content(context: Context, look: WidgetLook, colors: Palette, groups: List<WidgetGroup>) = Column(
        GlanceModifier.fillMaxSize().background(colors.background).cornerRadius(20.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        val openApp = actionStartActivity(Intent(context, MainActivity::class.java))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val left = groups.filter { it.name != WidgetGroup.DONE }.sumOf { it.rows.size }
            Text(
                if (left == 0) t("Hoy", "Today") else t("Hoy · $left", "Today · $left"),
                GlanceModifier.defaultWeight().padding(horizontal = 12.dp, vertical = if (look.isTight) 6.dp else 12.dp).clickable(openApp),
                TextStyle(colors.ink, 16.sp, FontWeight.Bold),
            )
            Icon(
                R.drawable.ic_plus, t("Capturar", "Capture"), colors,
                actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.CAPTURE)),
            )
        }
        if (groups.isEmpty()) {
            Text(t("Nada para hoy", "Nothing for today"), GlanceModifier.fillMaxWidth().padding(12.dp).clickable(openApp), TextStyle(colors.quiet, 14.sp))
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                for (group in groups) {
                    // What is done can always be put away.
                    val hasTitle = look.groups || group.name == WidgetGroup.DONE
                    val isOpen = !hasTitle || group.name !in look.closed
                    if (hasTitle) item(group.name.hashCode().toLong()) { Title(group, isOpen, look, colors) }
                    if (isOpen) items(group.rows, { "row ${it.actionId}".hashCode().toLong() }) { Line(it, look, colors, openApp) }
                }
            }
        }
    }

    @Composable
    private fun Title(group: WidgetGroup, isOpen: Boolean, look: WidgetLook, colors: Palette) = Row(
        GlanceModifier.fillMaxWidth().clickable(actionRunCallback<Fold>(actionParametersOf(GROUP to group.name)))
            .padding(start = 12.dp, end = 12.dp, top = if (look.isTight) 6.dp else 12.dp, bottom = if (look.isTight) 4.dp else 8.dp)
            .semantics { contentDescription = if (isOpen) t("${group.title}, abierto", "${group.title}, open") else t("${group.title}, cerrado", "${group.title}, closed") },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${group.title} · ${group.rows.size}", GlanceModifier.defaultWeight(), TextStyle(colors.accent, 13.sp, FontWeight.Bold), maxLines = 1)
        Image(
            ImageProvider(if (isOpen) R.drawable.ic_open else R.drawable.ic_closed), null, GlanceModifier.size(20.dp),
            colorFilter = ColorFilter.tint(colors.accent),
        )
    }

    @Composable
    private fun Line(row: WidgetRow, look: WidgetLook, colors: Palette, openApp: Action) = Column(GlanceModifier.fillMaxWidth()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (row.isDone) R.drawable.ic_circle_done else R.drawable.ic_circle,
                if (row.isDone) t("Hecho: ${row.title}. Deshacer", "Done: ${row.title}. Undo") else t("Completar ${row.title}", "Complete ${row.title}"),
                colors,
                if (row.needsApp) openApp
                else actionRunCallback<Touch>(actionParametersOf(ACTION to row.actionId, WAS_DONE to row.isDone)),
                look.isTight,
            )
            Column(GlanceModifier.defaultWeight().padding(vertical = if (look.isTight) 2.dp else 6.dp).clickable(openApp)) {
                Text(row.title, style = TextStyle(if (row.isDone) colors.quiet else colors.ink, 15.sp), maxLines = if (look.isTight) 1 else 2)
                if (row.note != null) Text(row.note!!, style = TextStyle(colors.quiet, 12.sp), maxLines = 1)
            }
        }
        Box(GlanceModifier.fillMaxWidth().height(1.dp).background(colors.line)) {}
    }

    @Composable
    private fun Icon(image: Int, description: String, colors: Palette, onClick: Action, isTight: Boolean = false) = Image(
        ImageProvider(image), description,
        GlanceModifier.size(width = 48.dp, height = if (isTight) 36.dp else 48.dp).padding(horizontal = 12.dp, vertical = if (isTight) 6.dp else 12.dp).clickable(onClick),
        colorFilter = ColorFilter.tint(colors.accent),
    )

    /** Closes a group, or opens it. */
    class Fold : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
            val widgets = (context.applicationContext as GtdApplication).widgets
            val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
            val group = parameters[GROUP] ?: return
            val look = widgets.of(id)
            widgets.change(id, look.copy(closed = if (group in look.closed) look.closed - group else look.closed + group))
        }
    }

    class Touch : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
            withContext(Dispatchers.IO) {
                val app = context.applicationContext as GtdApplication
                app.await().store.touchWidgetRow(parameters[ACTION] ?: return@withContext, parameters[WAS_DONE] == true)
            }
    }

    companion object {
        private val ACTION = ActionParameters.Key<String>("action")
        private val GROUP = ActionParameters.Key<String>("group")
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

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        (context.applicationContext as GtdApplication).widgets.forget(appWidgetIds)
        super.onDeleted(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(NEW_DAY, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) (context.applicationContext as GtdApplication).updateWidget()
        super.onReceive(context, intent)
    }

    companion object {
        const val NEW_DAY = "gtd.app.NEW_DAY"
    }
}
