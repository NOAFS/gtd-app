// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gtd.core.GameState
import gtd.core.Importance
import gtd.core.gameDays
import gtd.core.gameId
import kotlin.math.roundToInt

enum class GameStep { OFF, WAITING, COMPARING, CONNECTED }

enum class GameProblem { NOT_INSTALLED, ANOTHER_APP, DISCONNECTED, NO_ANSWER, UNREADABLE }

data class GameView(
    val step: GameStep = GameStep.OFF,
    /** What the other app calls itself, and its name for Android. */
    val name: String? = null,
    val id: String? = null,
    /** To compare with the one that the game shows. */
    val code: String? = null,
    /** The last that the game told. */
    val state: GameState? = null,
    val problem: GameProblem? = null,
    /** The ids of the tags that are shared. Some may no longer exist. */
    val tags: Set<String> = emptySet(),
)

/** The connection with a game on the same phone. */
interface GameControl {
    /** Readable from the screens, which follow its changes. */
    val view: GameView

    /** Lets a game ask to be connected, for a few minutes. */
    fun start()
    fun cancel()

    /** Connects the game that shows the [code]. False if it could not be. */
    fun accept(code: String): Boolean
    fun disconnect()

    /** Lets the game read how much is done of a tag, and what it is called, or no longer. */
    fun shareTag(id: String, isShared: Boolean)

    /** Asks the game how it is. */
    suspend fun refresh()
}

@Composable
fun GameScreen(ui: Ui) {
    val control = ui.platform.game ?: return
    val view = control.view
    var isDisconnecting by remember { mutableStateOf(false) }
    if (view.step == GameStep.CONNECTED) WhileVisible(view.id) { control.refresh() }

    Page(ui, t("Conexión con un juego", "Connection with a game")) {
        when (view.step) {
            GameStep.OFF -> {
                GroupHeader(t("Apagada", "Off"), null)
                Hint(
                    t(
                        "Un juego de este teléfono puede crecer con lo que haces. Se conecta sin internet y solo puede leer: no cambia nada de Urdimbre.",
                        "A game on this phone can grow with what you do. It connects without internet and can only read: it changes nothing in Urdimbre.",
                    ),
                )
                WhatIsShared(ui)
                MainButton(t("Conectar un juego", "Connect a game"), onClick = control::start)
            }
            GameStep.WAITING -> {
                GroupHeader(t("Esperando al juego", "Waiting for the game"), null)
                Hint(
                    t(
                        "Abre ahora el juego y elige allí conectar con Urdimbre. Después vuelve aquí. Hay diez minutos.",
                        "Open the game now and choose there to connect with Urdimbre. Then come back here. There are ten minutes.",
                    ),
                )
                WorkingBar()
                QuietButton(t("Cancelar", "Cancel"), control::cancel)
            }
            GameStep.COMPARING -> {
                val code = view.code.orEmpty()
                GroupHeader(view.name.orEmpty(), null)
                Hint(view.id.orEmpty())
                Hint(t("Esta app quiere conectarse. Comprueba que es tu juego y que enseña este mismo código:", "This app wants to connect. Check that it is your game and that it shows this same code:"))
                Text(
                    code.chunked(3).joinToString(" "), Modifier.fillMaxWidth().padding(20.dp),
                    style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center,
                )
                MainButton(t("Es el mismo, conectar", "It is the same, connect")) {
                    if (!control.accept(code)) ui.say(t("No se ha podido conectar. Prueba otra vez.", "It could not be connected. Try again."))
                }
                QuietButton(t("No es el mismo, cancelar", "It is not the same, cancel"), control::cancel)
            }
            GameStep.CONNECTED -> {
                GroupHeader(t("Conectado", "Connected"), null)
                view.name?.let { Hint(if (it == view.id) it else "$it · ${view.id}") }
                view.problem?.let { Hint(explain(it)) }
                view.state?.let { GameSummary(it) }
                WhatIsShared(ui, view.tags)
                TagsToShare(ui, control)
                NewBlock()
                OptionRow(t("Desconectar", "Disconnect"), t("El juego deja de poder leer. Lo que ya leyó sigue en él.", "The game can no longer read. What it has already read stays in it.")) { isDisconnecting = true }
            }
        }
    }
    if (isDisconnecting) ConfirmDialog(
        t("¿Desconectar el juego?", "Disconnect the game?"),
        t("Para volver a conectarlo habrá que comparar otro código.", "To connect it again, another code will have to be compared."),
        t("Desconectar", "Disconnect"), { isDisconnecting = false },
    ) {
        isDisconnecting = false
        control.disconnect()
    }
}

@Composable
private fun GameSummary(state: GameState) {
    @Composable fun line(what: String, vararg details: String?) = details.filterNotNull().filter { it.isNotEmpty() }.let { if (it.isNotEmpty()) Hint("$what: ${it.joinToString(" · ")}") }
    fun level(n: Int?) = n?.let { t("nivel $it", "level $it") }
    state.hero?.run { line(t("Héroe", "Hero"), name, level(level), progress?.let { t("${(it * 100).roundToInt()} % hasta el siguiente", "${(it * 100).roundToInt()}% of the way to the next") }) }
    state.village?.run { line(t("Poblado", "Village"), name, level(level), buildings?.let { if (it == 1) t("1 edificio", "1 building") else t("$it edificios", "$it buildings") }) }
}

/** What goes out, with the numbers of today as an example. */
@Composable
private fun WhatIsShared(ui: Ui, shared: Set<String> = emptySet()) {
    val store = ui.store
    val today = store.data.gameDays(store.today, 1, shared).single()
    val tags = store.data.tags.values.filter { it.id in shared }.sortedBy { it.name.lowercase() }
    GroupHeader(t("Qué se comparte", "What is shared"), null)
    Hint(
        t(
            "De los últimos 30 días: la fecha, cuántas cosas tocaban y cuántas hiciste de cada nivel y de cada etiqueta que elijas, si descansabas y cuándo cambió por última vez. Hoy sería:",
            "Of the last 30 days: the date, how many things there were to do and how many you did of each level and of each tag that you choose, whether you were resting and when it last changed. Today it would be:",
        ),
    )
    Hint(
        (Importance.entries.map { store.nameOf(it) to today.counts.getValue(it.gameId) } + tags.map { "#${it.name}" to today.tagCounts.getValue(it.id) })
            .joinToString("\n") { (name, count) -> "$name: " + t("${count.done} de ${count.planned}", "${count.done} of ${count.planned}") } + if (today.resting) "\n" + t("Descansando", "Resting") else "",
    )
    Hint(t("Nunca salen los nombres de lo que haces, las demás etiquetas, las notas, lo que anotas con números ni el motivo de un descanso.", "The names of what you do, the other tags, the notes, what you note with numbers and the reason for a rest never go out."))
}

@Composable
private fun TagsToShare(ui: Ui, control: GameControl) {
    val tags = ui.store.data.tags.values.sortedBy { it.name.lowercase() }
    if (tags.isEmpty()) return
    GroupHeader(t("Etiquetas que se comparten", "Tags that are shared"), null)
    Hint(
        t(
            "Toca las que quieras. El juego verá su nombre y cuántas cosas con ella hiciste, también en los últimos 30 días. De las demás no sabe nada.",
            "Touch the ones you want. The game will see their name and how many things with them you did, also in the last 30 days. Of the others it knows nothing.",
        ),
    )
    Choices(tags.map { it.id to it.name }, { it in control.view.tags }) { control.shareTag(it, it !in control.view.tags) }
}

private fun explain(problem: GameProblem) = when (problem) {
    GameProblem.NOT_INSTALLED -> t("El juego no está instalado. Urdimbre sigue igual sin él.", "The game is not installed. Urdimbre works just the same without it.")
    GameProblem.ANOTHER_APP -> t("La app instalada tiene otra firma, así que no puede leer nada. Si es tu juego, desconéctalo y conéctalo otra vez.", "The installed app has another signature, so it cannot read anything. If it is your game, disconnect it and connect it again.")
    GameProblem.DISCONNECTED -> t("El juego ya no reconoce esta conexión. Desconéctalo aquí y conéctalo otra vez.", "The game no longer knows this connection. Disconnect it here and connect it again.")
    GameProblem.NO_ANSWER -> t("El juego no ha contestado bien. Se probará otra vez al volver a esta pantalla.", "The game did not answer well. It will be tried again when you come back to this screen.")
    GameProblem.UNREADABLE -> t("Android no deja leer la clave de la conexión. Si sigue pasando, desconecta el juego y conéctalo otra vez.", "Android does not let the key of the connection be read. If it goes on, disconnect the game and connect it again.")
}
