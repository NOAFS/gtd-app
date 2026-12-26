// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.content.Intent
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
import gtd.ui.NotingInWidget
import gtd.ui.notingInWidget

/** What an action asks for when it is touched in the widget, over the home screen. Leaving it does nothing. */
class NotingActivity : ComponentActivity() {
    private var action by mutableStateOf<String?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppLanguage.override(base)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        action = intent.getStringExtra(ACTION)
        val app = application as GtdApplication
        setContent {
            // While the data are being read, the home screen is still seen.
            val opened = app.opened ?: return@setContent
            val store = opened.getOrNull()?.store
            val id = action
            key(id) {
                val noting = remember { id?.let { store?.notingInWidget(it) { measures, note -> app.completeInWidget(it, measures, note) } } }
                if (store != null && noting != null) AppTheme(store.look, store.accent) { NotingInWidget(noting, ::finish) }
                else LaunchedEffect(Unit) {
                    // The app says what happens to the data. Otherwise, the widget was showing something old.
                    if (store == null) startActivity(Intent(this@NotingActivity, MainActivity::class.java)) else app.updateWidget()
                    finish()
                }
            }
        }
    }

    /** Touching another line, or the same one, after going to the home screen without answering. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        action = intent.getStringExtra(ACTION)
    }

    companion object {
        private const val ACTION = "action"

        fun intent(context: Context, actionId: String): Intent = Intent(context, NotingActivity::class.java).putExtra(ACTION, actionId)
    }
}
