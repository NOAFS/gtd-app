// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import gtd.ui.Accent
import gtd.ui.App
import gtd.ui.AppTheme
import gtd.ui.Look
import gtd.ui.Navigator
import gtd.ui.Route

/** What the home screen opens when a widget is placed, and later to change its look. */
class WidgetActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppLanguage.override(base)?.let(::applyOverrideConfiguration)
    }

    override fun onStart() {
        super.onStart()
        (application as GtdApplication).lock.comeBack()
    }

    override fun onStop() {
        super.onStop()
        (application as GtdApplication).lock.leave()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as GtdApplication
        // Any app can open this, also with things inside that cannot be read.
        val id = runCatching { intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) }
            .getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        // The widget is good as it is, so leaving in any way keeps it.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        app.updateWidget()
        val nav = Navigator().apply {
            open(Route.LookOfWidget(id, fromOutside = true))
            onLeave = ::finish
        }
        setContent {
            AppTheme(app.opened?.getOrNull()?.store?.look ?: Look.SYSTEM, app.opened?.getOrNull()?.store?.accent ?: Accent.TERRACOTTA) {
                Guarded(app.lock) { app.opened?.getOrNull()?.let { App(it.store, nav, it.platform) } }
            }
        }
    }
}
