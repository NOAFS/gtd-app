// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.text.SpannableString
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TextAppearanceSpan
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.CheckboxDefaults
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.ToggleableStateKey
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import gtd.ui.PhoneColors
import gtd.ui.WidgetColors
import gtd.ui.WidgetGroup
import gtd.ui.WidgetLook
import gtd.ui.WidgetRow
import gtd.ui.WidgetShadow
import gtd.ui.WidgetShadowColor
import gtd.ui.colors
import gtd.ui.t
import gtd.ui.touchWidgetRow
import gtd.ui.widgetGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The colours of a widget, which the home screen chooses by whether the phone is dark. It cannot
 * choose the shadow, so if there is one it stays with the letters that it was made for.
 */
internal class Palette(look: WidgetLook, phone: PhoneColors, isDark: Boolean) {
    private val now = look.colors(isDark, phone)
    private val light = if (now.halo == null) look.colors(isDark = false, phone) else now
    private val dark = if (now.halo == null) look.colors(isDark = true, phone) else now
    val halo: Color? = now.halo
    val shadow: WidgetShadow = now.shadow
    /** The shadow of a drawing, which by itself is half as strong as its colour. */
    val behindDrawings = halo?.let { it.copy(alpha = if (shadow == WidgetShadow.SOFT) 0.6f else 1f) }?.let { ColorProvider(it, it) }
    private fun of(color: WidgetColors.() -> Color) = ColorProvider(light.color(), dark.color())
    val background = of { background }
    val ink = of { ink }
    val quiet = of { quiet }
    val title = of { title }
    val accent = of { accent }
    val line = of { line }
}

/** Of the circle, which is what makes a line high. */
private val WidgetLook.rowHeight: Int get() = if (isSmallest) 30 else if (isTight) 36 else 48

/**
 * Today on the home screen. A touch on the circle completes, and another one takes it back. A touch on
 * the name opens the action. What is completed stays in its place for a moment, because Android moves
 * the lines of a widget at once.
 */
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
            val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            Content(context, look, Palette(look, widgets.phoneColors.copy(app = store.accent), isDark), store.widgetGroups(widgets.held))
        }
    }

    @Composable
    internal fun Content(context: Context, look: WidgetLook, colors: Palette, groups: List<WidgetGroup>) = Column(
        GlanceModifier.fillMaxSize().background(colors.background).cornerRadius(20.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        val openApp = actionStartActivity(Intent(context, MainActivity::class.java))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val left = groups.filter { it.isAsked }.sumOf { it.count }
            Letters(
                context, colors, if (left == 0) t("Hoy", "Today") else t("Hoy · $left", "Today · $left"), { ink }, 16, isBold = true,
                modifier = GlanceModifier.defaultWeight().padding(horizontal = 12.dp, vertical = if (look.isSmallest) 2.dp else if (look.isTight) 6.dp else 12.dp).clickable(openApp),
            )
            Icon(
                R.drawable.ic_plus, R.drawable.ic_plus_shadow, t("Capturar", "Capture"), colors,
                actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.CAPTURE)), if (look.isSmallest) 36 else 48,
            )
        }
        if (groups.isEmpty()) {
            Letters(context, colors, t("Nada para hoy", "Nothing for today"), { quiet }, 14, modifier = GlanceModifier.fillMaxWidth().padding(12.dp).clickable(openApp))
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                for (group in groups) {
                    val isOpen = look.isOpen(group)
                    if (look.hasTitle(group)) item(group.name.hashCode().toLong()) { Title(context, group, isOpen, look, colors) }
                    if (isOpen) for ((part, rows) in if (look.groups) group.parts else mapOf(null to group.rows)) {
                        if (part != null) item("part ${group.name} $part".hashCode().toLong()) { Part(context, part, rows, look, colors, openApp) }
                        items(rows, { "row ${it.actionId}".hashCode().toLong() }) { Line(context, it, look, colors) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Title(context: Context, group: WidgetGroup, isOpen: Boolean, look: WidgetLook, colors: Palette) = Row(
        GlanceModifier.fillMaxWidth().clickable(actionRunCallback<Fold>(actionParametersOf(GROUP to group.name)))
            .padding(start = 12.dp, end = 12.dp, top = if (look.isSmallest) 3.dp else if (look.isTight) 6.dp else 12.dp, bottom = if (look.isSmallest) 1.dp else if (look.isTight) 4.dp else 8.dp)
            .semantics { contentDescription = if (isOpen) t("${group.title}, abierto", "${group.title}, open") else t("${group.title}, cerrado", "${group.title}, closed") },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Letters(context, colors, "${group.title} · ${group.count}", { title }, 13, isBold = true, modifier = GlanceModifier.defaultWeight())
        Drawing(
            if (isOpen) R.drawable.ic_open else R.drawable.ic_closed, if (isOpen) R.drawable.ic_open_shadow else R.drawable.ic_closed_shadow,
            null, colors, { title }, GlanceModifier.size(20.dp),
        )
    }

    /** A title inside a group, quieter than the one of the group. It does not close, so it has no arrow. */
    @Composable
    private fun Part(context: Context, title: String, rows: List<WidgetRow>, look: WidgetLook, colors: Palette, openApp: Action) = Letters(
        context, colors, "$title · ${rows.count { !it.isDone }}", { quiet }, 12,
        modifier = GlanceModifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = if (look.isSmallest) 1.dp else if (look.isTight) 4.dp else 8.dp, bottom = if (look.isTight) 0.dp else 2.dp).clickable(openApp),
    )

    @Composable
    private fun Line(context: Context, row: WidgetRow, look: WidgetLook, colors: Palette) = Column(GlanceModifier.fillMaxWidth()) {
        val open = actionStartActivity(MainActivity.intent(context, row.actionId))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (row.needsApp) Icon(R.drawable.ic_circle, R.drawable.ic_circle_shadow, t("Completar ${row.title}", "Complete ${row.title}"), colors, open, look.rowHeight)
            else if (row.asks) Ask(context, row, look, colors)
            else Check(row, look, colors)
            val ink: Palette.() -> ColorProvider = { if (row.isDone) quiet else ink }
            if (look.isOneLine) Row(GlanceModifier.defaultWeight().padding(end = 12.dp).clickable(open), verticalAlignment = Alignment.CenterVertically) {
                Letters(context, colors, row.title, ink, 15, isCrossedOut = row.isDone, note = look.noteOf(row), isNoteBeside = true, modifier = GlanceModifier.defaultWeight())
            } else Column(GlanceModifier.defaultWeight().padding(vertical = if (look.isTight) 2.dp else 6.dp).clickable(open)) {
                Letters(context, colors, row.title, ink, 15, isCrossedOut = row.isDone, maxLines = if (look.isTight) 1 else 2, note = look.noteOf(row))
            }
        }
        Box(GlanceModifier.fillMaxWidth().height(1.dp).background(colors.line)) {}
    }

    /**
     * The circle that completes. Since Android 12 the home screen itself fills it when it is touched,
     * and only that one. Before, it waits for the app.
     */
    @Composable
    private fun Check(row: WidgetRow, look: WidgetLook, colors: Palette) {
        val description = if (row.isDone) t("Hecho: ${row.title}. Deshacer", "Done: ${row.title}. Undo") else t("Completar ${row.title}", "Complete ${row.title}")
        val onTouch = actionRunCallback<Touch>(actionParametersOf(ACTION to row.actionId, WAS_DONE to row.isDone))
        val shadow = if (row.isDone) R.drawable.ic_circle_done_shadow else R.drawable.ic_circle_shadow
        if (SDK_INT < S) return Icon(if (row.isDone) R.drawable.ic_circle_done else R.drawable.ic_circle, shadow, description, colors, onTouch, look.rowHeight)
        Box(GlanceModifier.size(width = 48.dp, height = look.rowHeight.dp), contentAlignment = Alignment.Center) {
            Shadow(shadow, colors, GlanceModifier.size(24.dp))
            CheckBox(
                row.isDone, onTouch, GlanceModifier.semantics { contentDescription = description },
                colors = CheckboxDefaults.colors(checkedColor = colors.accent, uncheckedColor = colors.accent),
            )
        }
    }

    /**
     * The circle of what has something to note, which opens the questions. It is not one that the home
     * screen fills by itself, because leaving them without answering does not complete anything.
     */
    @Composable
    private fun Ask(context: Context, row: WidgetRow, look: WidgetLook, colors: Palette) = Icon(
        if (row.isDone) R.drawable.ic_circle_done else R.drawable.ic_circle, if (row.isDone) R.drawable.ic_circle_done_shadow else R.drawable.ic_circle_shadow,
        if (row.isDone) t("Hecho: ${row.title}. Cambiar lo anotado", "Done: ${row.title}. Change what was noted") else t("Completar ${row.title}", "Complete ${row.title}"),
        colors, actionStartActivity(NotingActivity.intent(context, row.actionId)), look.rowHeight,
    )

    @Composable
    private fun Icon(image: Int, shadow: Int, description: String, colors: Palette, onClick: Action, height: Int) = Box(
        GlanceModifier.size(width = 48.dp, height = height.dp).clickable(onClick), contentAlignment = Alignment.Center,
    ) { Drawing(image, shadow, description, colors, { accent }, GlanceModifier.size(24.dp)) }

    @Composable
    private fun Drawing(image: Int, shadow: Int, description: String?, colors: Palette, color: Palette.() -> ColorProvider, modifier: GlanceModifier) = Box(modifier) {
        Shadow(shadow, colors, modifier)
        Image(ImageProvider(image), description, modifier, colorFilter = ColorFilter.tint(colors.color()))
    }

    @Composable
    private fun Shadow(image: Int, colors: Palette, modifier: GlanceModifier) {
        val color = colors.behindDrawings ?: return
        repeat(if (colors.shadow == WidgetShadow.STRONG) 2 else 1) { Image(ImageProvider(image), null, modifier, colorFilter = ColorFilter.tint(color)) }
    }

    /** Glance cannot give letters a shadow. If they have it, they go in a file of their own. */
    @Composable
    private fun Letters(
        context: Context,
        colors: Palette,
        text: String,
        color: Palette.() -> ColorProvider,
        size: Int,
        isBold: Boolean = false,
        isCrossedOut: Boolean = false,
        maxLines: Int = 1,
        note: String? = null,
        /** After the text, at the end of its line, instead of below. It has to be in a row. */
        isNoteBeside: Boolean = false,
        modifier: GlanceModifier = GlanceModifier,
    ) {
        val halo = colors.halo
        if (halo == null) {
            Text(text, modifier, TextStyle(colors.color(), size.sp, if (isBold) FontWeight.Bold else null, textDecoration = if (isCrossedOut) TextDecoration.LineThrough else null), maxLines = maxLines)
            // A long note leaves most of the line to the name.
            val beside = GlanceModifier.padding(start = 8.dp).let { if (note != null && note.length > LONG_NOTE) it.width(NOTE_WIDTH.dp) else it }
            note?.let { Text(it, if (isNoteBeside) beside else modifier, TextStyle(colors.quiet, NOTE_SIZE.sp, textAlign = if (isNoteBeside) TextAlign.End else null), maxLines = 1) }
            return
        }
        val shadow = shadowOf(context, halo, colors.shadow)
        val views = RemoteViews(context.packageName, if (isNoteBeside) R.layout.widget_line_shadow else R.layout.widget_text_shadow).apply {
            setTextViewText(
                R.id.widget_text,
                SpannableString(text).apply {
                    setSpan(shadow, 0, length, 0)
                    if (isBold) setSpan(StyleSpan(Typeface.BOLD), 0, length, 0)
                    if (isCrossedOut) setSpan(StrikethroughSpan(), 0, length, 0)
                },
            )
            setTextColor(R.id.widget_text, colors.color().getColor(context).toArgb())
            setTextViewTextSize(R.id.widget_text, TypedValue.COMPLEX_UNIT_SP, size.toFloat())
            setInt(R.id.widget_text, "setMaxLines", maxLines)
            // In the same file, because of two of them one below the other Glance only leaves space for the first.
            setViewVisibility(R.id.widget_note, if (note == null) View.GONE else View.VISIBLE)
            setTextViewText(R.id.widget_note, note?.let { SpannableString(it).apply { setSpan(shadow, 0, length, 0) } })
            setTextColor(R.id.widget_note, colors.quiet.getColor(context).toArgb())
            setTextViewTextSize(R.id.widget_note, TypedValue.COMPLEX_UNIT_SP, NOTE_SIZE.toFloat())
        }
        AndroidRemoteViews(views, modifier)
    }

    /** Closes a group, or opens it. */
    class Fold : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
            val widgets = (context.applicationContext as GtdApplication).widgets
            val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
            val group = parameters[GROUP] ?: return
            widgets.change(id, widgets.of(id).folding(group))
        }
    }

    class Touch : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
            withContext(Dispatchers.IO) { oneAtATime.withLock { touch(context, glanceId, parameters) } }

        private suspend fun touch(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
            val app = context.applicationContext as GtdApplication
            val store = app.await().store
            val action = parameters[ACTION] ?: return
            val held = app.widgets.held.firstOrNull { it.actionId == action }
            // What the circle shows now, which may not be what the app last drew.
            val isDone = parameters[ToggleableStateKey] ?: (parameters[WAS_DONE] != true)
            if (isDone) {
                if (held == null) app.completeInWidget(action)
            } else if (held != null) {
                // Exactly what that touch did, even if there was something else of the same action before.
                held.undo()
                app.widgets.release(held)
            } else {
                store.touchWidgetRow(action, wasDone = true)
            }
            // Without waiting for other changes, so that the answer comes soon.
            update(context, glanceId)
        }

        private suspend fun update(context: Context, widget: GlanceId) = TodayWidget().update(context, widget)
    }

    companion object {
        private const val NOTE_SIZE = 12
        /** In letters. From here on, a note beside the name takes [NOTE_WIDTH] and is cut. */
        private const val LONG_NOTE = 20
        /** The same as in widget_line_shadow. */
        private const val NOTE_WIDTH = 130
        private val oneAtATime = Mutex()

        /** The only shadow that can be sent to the home screen, which has to come from a style. */
        private fun shadowOf(context: Context, color: Color, amount: WidgetShadow): TextAppearanceSpan {
            val theme = SHADOW_COLORS[color] ?: if (color.luminance() < 0.5f) R.style.Shadow_Black else R.style.Shadow_White
            val style = when (amount) {
                WidgetShadow.SOFT -> R.style.ShadowText_Soft
                WidgetShadow.STRONG -> R.style.ShadowText_Strong
                else -> R.style.ShadowText_Medium
            }
            return TextAppearanceSpan(ContextThemeWrapper(context, theme), style)
        }

        internal val SHADOW_COLORS = mapOf(
            WidgetShadowColor.BLACK.dark to R.style.Shadow_Black, WidgetShadowColor.WHITE.light to R.style.Shadow_White,
            WidgetShadowColor.GREEN.light to R.style.Shadow_Green_Light, WidgetShadowColor.GREEN.dark to R.style.Shadow_Green_Dark,
            WidgetShadowColor.BLUE.light to R.style.Shadow_Blue_Light, WidgetShadowColor.BLUE.dark to R.style.Shadow_Blue_Dark,
            WidgetShadowColor.PURPLE.light to R.style.Shadow_Purple_Light, WidgetShadowColor.PURPLE.dark to R.style.Shadow_Purple_Dark,
            WidgetShadowColor.ORANGE.light to R.style.Shadow_Orange_Light, WidgetShadowColor.ORANGE.dark to R.style.Shadow_Orange_Dark,
        )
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
        if (intent.action in setOf(NEW_DAY, RELEASE, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) (context.applicationContext as GtdApplication).updateWidget()
        super.onReceive(context, intent)
    }

    companion object {
        const val NEW_DAY = "gtd.app.NEW_DAY"
        const val RELEASE = "gtd.app.RELEASE"
    }
}
