// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The pictures that the app can have on the home screen. */
enum class AppIcon { CONSTELLATION, NIGHT, GLASS }

/** Lets the person choose the picture of the app on the home screen. */
interface IconControl {
    val chosen: AppIcon
    fun choose(new: AppIcon)

    /** The whole square, without the shape that each home screen gives it. */
    @Composable fun Picture(icon: AppIcon, modifier: Modifier)
}

private fun nameOf(icon: AppIcon) = when (icon) {
    AppIcon.CONSTELLATION -> t("Constelación", "Constellation")
    AppIcon.NIGHT -> t("Noche", "Night")
    AppIcon.GLASS -> t("Vidriera", "Stained glass")
}

@Composable
internal fun IconChoice(control: IconControl) {
    val shape = RoundedCornerShape(20.dp)
    var asking by remember { mutableStateOf<AppIcon?>(null) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (icon in AppIcon.entries) {
            val isChosen = icon == control.chosen
            Column(
                Modifier.weight(1f).clip(shape).selectable(isChosen, role = Role.RadioButton) { if (!isChosen) asking = icon }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val edge = if (isChosen) MaterialTheme.colorScheme.primary else Color.Transparent
                control.Picture(icon, Modifier.border(3.dp, edge, shape).padding(6.dp).size(64.dp).clip(RoundedCornerShape(15.dp)))
                Text(nameOf(icon), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
    }
    Hint(
        t(
            "Al cambiarlo, algunas pantallas de inicio quitan el icono que habías colocado. Si pasa, vuelve a ponerlo desde la lista de aplicaciones.",
            "When it changes, some home screens take away the icon that you had placed. If so, put it back from the list of apps.",
        ),
    )
    // Android takes away the app from the screen when the entry that opened it is turned off, and it would look like a failure.
    asking?.let { new ->
        ConfirmDialog(
            t("¿Cambiar el icono?", "Change the icon?"),
            t("Android puede cerrar la app al cambiarlo. Si lo hace, ábrela otra vez con el icono nuevo.", "Android may close the app when it changes. If so, open it again with the new icon."),
            t("Cambiar", "Change"), { asking = null },
        ) { control.choose(new) }
    }
}
