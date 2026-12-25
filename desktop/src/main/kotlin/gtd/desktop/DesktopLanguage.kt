// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.ui.Language
import gtd.ui.LanguageChoice
import gtd.ui.LanguageControl
import java.util.Locale

/** The language of the program on this computer. It is not synchronised. */
class DesktopLanguage(private val home: Home, private val system: Locale = Locale.getDefault()) : LanguageControl {
    override var chosen by mutableStateOf(kept())
        private set

    init { use() }

    private fun kept(): LanguageChoice {
        val name = runCatching { home.file(FILE).readText() }.getOrNull()
        return LanguageChoice.entries.firstOrNull { it.name == name } ?: LanguageChoice.SYSTEM
    }

    override fun choose(new: LanguageChoice) {
        chosen = new
        runCatching { home.write(FILE, new.name.encodeToByteArray()) }.onFailure { println("The language could not be kept: $it") }
        use()
    }

    private fun use() {
        Language.isSpanish = when (chosen) {
            LanguageChoice.SPANISH -> true
            LanguageChoice.ENGLISH -> false
            // Who has the computer in another language of Spain also reads Spanish better than English.
            LanguageChoice.SYSTEM -> system.language in setOf("es", "ca", "gl", "eu", "ast", "an", "oc")
        }
        // For what Java writes, such as the months of the calendar. That of the system also says the country.
        val language = if (Language.isSpanish) "es" else "en"
        Locale.setDefault(if (chosen == LanguageChoice.SYSTEM || system.language == language) system else Locale.forLanguageTag(language))
    }

    private companion object {
        const val FILE = "language"
    }
}
