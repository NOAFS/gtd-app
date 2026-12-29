// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import gtd.ui.AppTheme
import gtd.ui.LINK_SCHEME
import gtd.ui.NotingInWidget
import gtd.ui.notingFor
import gtd.ui.notingInWidget
import kotlinx.datetime.LocalDate

/** What an action asks for when it is touched in the widget, or when its reminder is touched, over what there was. Leaving it does nothing. */
class NotingActivity : ComponentActivity() {
    /** The action, and the day of its reminder or null if it comes from the widget. */
    private var asked by mutableStateOf<Pair<String?, LocalDate?>>(null to null)

    private fun open(id: String) = startActivity(AppActivity.intent(this, id))

    private fun read(intent: Intent) {
        asked = intent.getStringExtra(ACTION) to intent.getStringExtra(DAY)?.let(LocalDate::parse)
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppLanguage.override(base)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        read(intent)
        val app = application as GtdApplication
        setContent {
            // While the data are being read, the home screen is still seen.
            val opened = app.opened ?: return@setContent
            val store = opened.getOrNull()?.store
            val reminders = opened.getOrNull()?.reminders
            val (id, day) = asked
            key(asked) {
                val noting = remember {
                    when {
                        id == null -> null
                        day == null -> store?.notingInWidget(id) { measures, note -> app.completeInWidget(id, measures, note) }
                        else -> store?.notingFor(day, id, { open(id) }) { measures, note -> reminders?.complete(id, day, measures, note) }
                    }
                }
                if (store != null && noting != null) AppTheme(store.look, store.accent) { NotingInWidget(noting, ::finish) }
                else LaunchedEffect(Unit) {
                    // The app says what happens to the data. Otherwise, the widget or the reminder was something old.
                    if (store == null) startActivity(Intent(this@NotingActivity, AppActivity::class.java)) else app.updateWidget()
                    if (store != null && id != null && day != null) {
                        reminders?.remove(id)
                        open(id)
                    }
                    finish()
                }
            }
        }
    }

    /** Touching another line, or the same one, after going to the home screen without answering. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    companion object {
        private const val ACTION = "action"
        private const val DAY = "day"

        fun intent(context: Context, actionId: String): Intent = Intent(context, NotingActivity::class.java).putExtra(ACTION, actionId)

        /** From the reminder of [day]. Its address keeps apart those of several reminders, which Android would take for the same one. */
        fun intent(context: Context, actionId: String, day: LocalDate): Intent =
            intent(context, actionId).putExtra(DAY, "$day").setData(Uri.parse("$LINK_SCHEME://action/$actionId"))
    }
}
