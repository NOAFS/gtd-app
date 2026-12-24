// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.ui.Language
import gtd.ui.LanguageChoice
import gtd.ui.LanguageControl
import java.util.Locale

/**
 * The language of the app. Since Android 13 the system keeps it, and it can also be changed in the
 * settings of Android. Before that, the app does. It is not synchronised: each phone has its own.
 */
class AppLanguage(private val context: Context, private val onChosen: () -> Unit) : LanguageControl {
    override var chosen by mutableStateOf(LanguageChoice.SYSTEM)
        private set

    /** [configuration] is that of the app, which since Android 13 already has the chosen language. */
    fun read(configuration: Configuration) {
        chosen = stored(context)
        Language.isSpanish = when (chosen) {
            LanguageChoice.SPANISH -> true
            LanguageChoice.ENGLISH -> false
            LanguageChoice.SYSTEM -> isSpanish(configuration)
        }
    }

    /**
     * The system has changed something. Since Android 13 the language comes in [configuration], and
     * asking for the chosen one at this moment could still give the one before.
     */
    fun follow(configuration: Configuration) {
        read(configuration)
        if (SDK_INT >= TIRAMISU) Language.isSpanish = isSpanish(configuration)
    }

    /** Who has the phone in another language of Spain also reads Spanish better than English. */
    private fun isSpanish(configuration: Configuration) = configuration.locales[0].language in setOf("es", "ca", "gl", "eu", "ast", "an", "oc")

    override fun choose(new: LanguageChoice) {
        if (SDK_INT >= TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java)
            // That of the system if it has it, because it also says the country.
            val locale = tagOf(new)?.let { tag -> all(manager.systemLocales).firstOrNull { it.language == tag } ?: Locale.forLanguageTag(tag) }
            manager.applicationLocales = if (locale == null) LocaleList.getEmptyLocaleList() else LocaleList(locale)
        } else {
            preferences(context).edit().putString(LANGUAGE, tagOf(new)).apply()
        }
        read(context.resources.configuration)
        onChosen()
    }

    companion object {
        private const val LANGUAGE = "language"

        private fun preferences(context: Context) = context.getSharedPreferences(LANGUAGE, Context.MODE_PRIVATE)

        private fun all(locales: LocaleList) = List(locales.size()) { locales[it] }

        private fun tagOf(choice: LanguageChoice) = when (choice) {
            LanguageChoice.SYSTEM -> null
            LanguageChoice.SPANISH -> "es"
            LanguageChoice.ENGLISH -> "en"
        }

        private fun stored(context: Context): LanguageChoice {
            val tag = if (SDK_INT >= TIRAMISU) all(context.getSystemService(LocaleManager::class.java).applicationLocales).firstOrNull()?.language
            else preferences(context).getString(LANGUAGE, null)
            return LanguageChoice.entries.firstOrNull { tagOf(it) == tag } ?: LanguageChoice.ENGLISH
        }

        /** What an activity has to change so that what Android writes, such as the calendar, is in the chosen language too. */
        fun override(context: Context): Configuration? {
            if (SDK_INT >= TIRAMISU) return null
            return tagOf(stored(context))?.let { tag -> Configuration().apply { setLocale(Locale.forLanguageTag(tag)) } }
        }
    }
}
