// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import gtd.core.Action
import gtd.core.Attribute
import gtd.core.Gain
import gtd.core.Prize
import gtd.core.Purchase
import gtd.core.Rewards
import gtd.core.at
import gtd.data.Database
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus

@Composable
private fun rewards(ui: Ui) = remember(ui.store.data, ui.store.today) { Rewards(ui.store.data, ui.store.today) }

private fun coins(n: Int) = if (n == 1) t("1 moneda", "1 coin") else t("$n monedas", "$n coins")

private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

/** The total of each attribute and what it gained in a year. Touching one says where it comes from. */
@Composable
fun AttributesScreen(ui: Ui) {
    val store = ui.store
    val rewards = rewards(ui)
    val totals = rewards.totals()
    val year = rewards.totals(store.today.minus(1, DateTimeUnit.YEAR))
    var open by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Attribute?>(null) }
    Page(ui, t("Atributos", "Attributes")) {
        val attributes = store.data.attributes.values.sortedBy { it.order }
        if (attributes.isEmpty()) {
            Hint(
                t(
                    "Crea los que quieras, como Fuerza o Sabiduría. Después, en «Más opciones» de cada acción, di cuánto suma.",
                    "Create the ones you want, such as Strength or Wisdom. Then say how much each action gives, in its “More options”.",
                ),
            )
        }
        for (one in attributes) {
            ValueRow(one.name, "${totals[one.id] ?: 0}") { open = if (open == one.id) null else one.id }
            Hint(t("En el último año: ", "In the last year: ") + signed(year[one.id] ?: 0))
            if (open == one.id) {
                for ((action, n) in rewards.sources(one.id).take(10)) Hint("${action.name}: ${signed(n)}")
                QuietButton(t("Cambiar el nombre", "Rename")) { renaming = one }
                QuietButton(t("Borrar", "Delete")) { ui.offerUndo(t("${one.name}, borrado", "${one.name}, deleted"), store.delete(one)) }
            }
        }
        AddField(t("Nuevo atributo", "New attribute")) { store.save(Attribute(Database.newId(), it, (attributes.maxOfOrNull { a -> a.order } ?: 0.0) + 1)) }
    }
    renaming?.let { one -> AskDialog(t("Nombre", "Name"), one.name, onClose = { renaming = null }) { store.save(one.copy(name = it)) } }
}

/** The balance and what it can be exchanged for. Nothing outside this screen invites to come here. */
@Composable
fun PrizesScreen(ui: Ui) {
    val store = ui.store
    val balance = rewards(ui).balance
    var taking by remember { mutableStateOf<Prize?>(null) }
    var pricing by remember { mutableStateOf<String?>(null) }
    Page(ui, t("Recompensas", "Rewards")) {
        Text(coins(balance), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        val prizes = store.data.prizes.values.sortedBy { it.order }
        for (prize in prizes) {
            PrizeRow(prize, prize.price <= balance, { taking = prize }) {
                ui.offerUndo(t("${prize.name}, borrada", "${prize.name}, deleted"), store.delete(prize))
            }
        }
        if (prizes.isNotEmpty()) Hint(t("Mantén pulsada una para borrarla.", "Hold one to delete it."))
        AddField(t("Nueva recompensa", "New reward")) { pricing = it }
        val taken = store.data.purchases.values.sortedByDescending { it.day }
        if (taken.isNotEmpty()) GroupHeader(t("Canjeadas", "Taken"), "${taken.size}")
        for (one in taken.take(30)) Hint("${one.name}, ${one.price} · ${relativeDate(one.day, store.today)}")
    }
    taking?.let { prize ->
        AlertDialog(
            onDismissRequest = { taking = null },
            title = { Text(prize.name) },
            text = { Text(t("Después tendrás ", "Afterwards you will have ") + coins(balance - prize.price) + ".") },
            confirmButton = {
                TextButton({
                    taking = null
                    ui.offerUndo(prize.name, store.save(Purchase(Database.newId(), prize.name, prize.price, store.today, prize.id)))
                }) { Text(t("Canjear", "Take it")) }
            },
            dismissButton = { TextButton({ taking = null }) { Text(t("Cancelar", "Cancel")) } },
        )
    }
    pricing?.let { name ->
        AskDialog(t("¿Cuántas monedas cuesta?", "How many coins does it cost?"), isNumber = true, onClose = { pricing = null }) { answer ->
            val price = readNumber(answer)?.toInt() ?: return@AskDialog
            store.save(Prize(Database.newId(), name, price, (store.data.prizes.values.maxOfOrNull { it.order } ?: 0.0) + 1))
        }
    }
}

fun describe(gain: Gain?, store: AppStore): String {
    val parts = gain?.attributes.orEmpty().filter { it.value != 0 }.mapNotNull { (id, n) -> store.data.attributes[id]?.let { "${it.name} ${signed(n)}" } } +
        listOfNotNull(gain?.coins?.takeIf { it != 0 }?.let(::coins))
    return parts.joinToString().ifEmpty { t("Nada", "Nothing") }
}

/** How much an action gives from today on. */
@Composable
fun GainDialog(ui: Ui, action: Action, onClose: () -> Unit, onChange: (Gain) -> Unit) {
    val store = ui.store
    val settings = store.data.settings
    val gain = action.gains.at(store.today) ?: Gain()
    ListDialog(t("Al hacerlo suma", "Doing it gives"), onClose, closeText = t("Listo", "Done")) {
        if (settings.attributes) {
            val attributes = store.data.attributes.values.sortedBy { it.order }
            if (attributes.isEmpty()) {
                QuietButton(t("Crear atributos", "Create attributes")) {
                    onClose()
                    ui.nav.open(Route.Attributes)
                }
            }
            for (one in attributes) Stepper(one.name, gain.attributes[one.id] ?: 0, 0..20) { onChange(gain.copy(attributes = gain.attributes + (one.id to it))) }
        }
        if (settings.coins) Stepper(t("Monedas", "Coins"), gain.coins, 0..100) { onChange(gain.copy(coins = it)) }
        if (settings.penalties) {
            SwitchRow(t("Restar si no lo hago", "Take away if I miss it"), t("Una sola vez, y nunca si lo saltas o aplazas", "Only once, and never if you skip or postpone it"), gain.penalty) {
                onChange(gain.copy(penalty = it))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrizeRow(prize: Prize, canTake: Boolean, onTake: () -> Unit, onDelete: () -> Unit) = Row(
    Modifier.fillMaxWidth()
        .combinedClickable(
            role = Role.Button, onClickLabel = if (canTake) t("Canjear", "Take it") else null,
            onLongClickLabel = t("Borrar", "Delete"), onLongClick = onDelete, onClick = { if (canTake) onTake() },
        )
        .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val color = if (canTake) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Text(prize.name, Modifier.weight(1f), color, style = MaterialTheme.typography.bodyLarge)
    Text("${prize.price}", color = color, style = MaterialTheme.typography.bodyLarge)
}
