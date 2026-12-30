// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.Bundle
import android.util.Log
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gtd.ui.Accent
import gtd.ui.App
import gtd.ui.AppTheme
import gtd.ui.LINK_SCHEME
import gtd.ui.Look
import gtd.ui.Navigator
import gtd.ui.Notice
import gtd.ui.Route
import gtd.ui.follow
import gtd.ui.isDark
import gtd.ui.t

class AppActivity : ComponentActivity() {
    private val app get() = application as GtdApplication
    private val nav = Navigator()

    /** What another app has shared, until the data are ready to receive it. */
    private var shared by mutableStateOf<String?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppLanguage.override(base)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        nav.onLeave = ::finish
        val saved = savedInstanceState?.getString(PLACE)
        if (saved != null) {
            nav.restore(saved)
            shared = savedInstanceState.getString(SHARED)
        } else handle(intent)
        setContent {
            val look = app.opened?.getOrNull()?.store?.look ?: Look.SYSTEM
            val isDark = look.isDark()
            LaunchedEffect(isDark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
                enableEdgeToEdge(bars, bars)
            }
            if (SDK_INT >= TIRAMISU) {
                val isHidden = app.opened?.getOrNull()?.store?.hidesInRecents == true || app.lock.isOn
                LaunchedEffect(isHidden) { setRecentsScreenshotEnabled(!isHidden) }
            } else {
                // Older ones cannot leave out only that picture, so nothing can be photographed either.
                val isSecret = app.lock.isOn
                LaunchedEffect(isSecret) { if (isSecret) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE) }
                val language = app.language.chosen
                val atFirst = remember { language }
                LaunchedEffect(language) { if (language != atFirst) recreate() }
            }
            AppTheme(look, app.opened?.getOrNull()?.store?.accent ?: Accent.TERRACOTTA) {
                when (val opened = app.opened) {
                    null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                    else -> opened.fold({ Guarded(app.lock) { Ready(it) } }) { Failed(it) }
                }
            }
        }
    }

    @Composable
    private fun Ready(opened: GtdApplication.Opened) {
        shared?.let {
            opened.store.addToDraft(it)
            shared = null
        }
        App(opened.store, nav, opened.platform)
        BackHandler(nav.canGoBack, nav::back)
        var isToldAbout by remember { mutableStateOf(opened.recoveredFrom == null || app.hasToldAboutRecovery) }
        if (!isToldAbout) {
            Notice(
                t("Se ha recuperado una copia", "A copy has been recovered"),
                if (opened.recoveredFrom!!.year == 1970) {
                    t(
                        "El archivo con tus datos estaba dañado y no había ninguna copia. Se ha guardado aparte. Si sincronizas, vuelve a conectar para recuperarlo todo.",
                        "The file with your data was damaged and there was no copy. It has been kept aside. If you synchronise, connect again to get everything back.",
                    )
                } else {
                    t(
                        "El archivo con tus datos estaba dañado. Se usa la copia del ${opened.recoveredFrom}. Lo que hicieras después volverá al sincronizar, si lo tienes activado.",
                        "The file with your data was damaged. The copy of ${opened.recoveredFrom} is in use. What you did later will come back when synchronising, if it is on.",
                    )
                },
            ) {
                app.hasToldAboutRecovery = true
                isToldAbout = true
            }
        }
    }

    @Composable
    private fun Failed(error: Throwable) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                t("No se pueden abrir tus datos. Siguen en el teléfono, sin tocar.", "Your data cannot be opened. They are still on the phone, untouched.") +
                    "\n\n${error.message}",
                Modifier.padding(32.dp),
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        app.lock.comeBack()
    }

    override fun onResume() {
        super.onResume()
        app.language.read(app.resources.configuration)
        app.comeBack()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) app.lock.leave()
        app.leave()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PLACE, nav.save())
        // The dark mode can come on before the data are open, or while the password is asked for.
        outState.putString(SHARED, shared)
    }

    /** Any app can send one, also with things inside that cannot be read, which would close this one. */
    private fun handle(intent: Intent) {
        try {
            read(intent)
        } catch (e: RuntimeException) {
            Log.w("gtd", "What another app sent cannot be read: ${e.javaClass.simpleName}")
        }
    }

    private fun read(intent: Intent) {
        // Coming back from the list of recent apps repeats what opened it, such as a text already noted.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.isHierarchical && it.scheme == LINK_SCHEME }
        if (link != null) {
            shared = link.takeIf { it.host == "capture" }?.getQueryParameter("text")?.take(MAX_SHARED)
            return nav.follow(link.host, link.lastPathSegment, link::getQueryParameter)
        }
        if (intent.action == SHOW) {
            // Steps and marks are those of the day in view, and the widget only has the present one.
            app.opened?.getOrNull()?.store?.run {
                refreshDay()
                show(today)
            }
            intent.getStringExtra(ID)?.let { nav.openOverToday(Route.EditAction(it)) }
            return
        }
        val text = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)
        if (text != null) shared = text.take(MAX_SHARED)
        if (text != null || intent.action == CAPTURE) nav.open(Route.Capture(fromOutside = true))
    }

    companion object {
        const val CAPTURE = "gtd.app.CAPTURE"
        private const val SHOW = "gtd.app.SHOW"
        private const val ID = "id"
        private const val PLACE = "place"
        private const val SHARED = "shared"

        // Another app could send any amount of text.
        private const val MAX_SHARED = 100_000

        /** Opens the action with this id, from the widget. If it is gone, its screen goes back to Today by itself. */
        fun intent(context: Context, actionId: String): Intent = Intent(context, AppActivity::class.java).setAction(SHOW).putExtra(ID, actionId)
    }
}
