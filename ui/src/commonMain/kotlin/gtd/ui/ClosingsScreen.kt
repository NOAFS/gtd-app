// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState

/** Why the app has closed by itself, to be able to tell whoever has to put it right. */
@Composable
fun ClosingsScreen(ui: Ui) = Page(ui, t("Cierres inesperados", "Unexpected closings")) {
    val closings by produceState<List<Closing>?>(null) { value = ui.platform.closings() }
    Hint(
        t(
            "Se queda en este teléfono y no lleva nada de lo que escribes. Si algo falla, cópialo y envíalo.",
            "It stays on this phone and has nothing of what you write. If something fails, copy it and send it.",
        ),
    )
    val all = closings ?: return@Page
    if (all.isEmpty()) return@Page Empty(t("No hay ninguno", "There are none"))
    MainButton(t("Copiar todo", "Copy all")) {
        ui.platform.copy("Urdimbre ${ui.platform.version}\n\n" + all.joinToString("\n\n") { "${moment(it.time)} · ${it.what}\n${it.details}" })
        ui.say(t("Copiado", "Copied"))
    }
    for (one in all) {
        GroupHeader(moment(one.time), null)
        Hint(one.what)
    }
}
