// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gtd.core.Importance
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** How one widget of the home screen looks. Each one has its own. */
@Serializable
data class WidgetLook(
    val groups: Boolean = true,
    /** Of the background, from 0 to 100. */
    val opacity: Int = 100,
    val background: WidgetBackground = WidgetBackground.SYSTEM,
    val accent: WidgetAccent = WidgetAccent.APP,
    val text: WidgetText = WidgetText.AUTO,
    val isTight: Boolean = false,
    /** The groups that are closed, by name. */
    val closed: Set<String> = setOf(WidgetGroup.DONE),
    /** Apart from [closed], because the widgets there were before did not know that it had to begin closed. */
    val isPausedOpen: Boolean = false,
) {
    /** What is not asked for can always be put away. */
    fun hasTitle(group: WidgetGroup): Boolean = groups || !group.isAsked

    fun isOpen(group: WidgetGroup): Boolean = !hasTitle(group) || if (group.name == WidgetGroup.PAUSED) isPausedOpen else group.name !in closed

    /** With the group called [name] closed if it was open, or open if it was closed. */
    fun folding(name: String): WidgetLook = when (name) {
        WidgetGroup.PAUSED -> copy(isPausedOpen = !isPausedOpen)
        in closed -> copy(closed = closed - name)
        else -> copy(closed = closed + name)
    }
}

/** With its colour when the phone is light and when it is dark. */
@Serializable
enum class WidgetBackground(internal val light: Color?, internal val dark: Color?) {
    SYSTEM(Color(0xFFFBF8F6), Color(0xFF221B18)),
    LIGHT(Color(0xFFFBF8F6), Color(0xFFFBF8F6)),
    DARK(Color(0xFF221B18), Color(0xFF221B18)),
    WALLPAPER(null, null),
    GREEN(Color(0xFFD3E9E2), Color(0xFF123A31)),
    BLUE(Color(0xFFDCE8F7), Color(0xFF16294A)),
    PURPLE(Color(0xFFE9E1F5), Color(0xFF2F2147)),
    BROWN(Color(0xFFF1E5D6), Color(0xFF3B2A1A)),
}

@Serializable
enum class WidgetAccent(internal val light: Color?, internal val dark: Color?) {
    /** Turned to the colour that the person chose for the app. */
    APP(Color(0xFFA84A32), Color(0xFFF2B09A)),
    WALLPAPER(null, null),
    GREEN(Color(0xFF1D6B5B), Color(0xFF86CDB9)),
    BLUE(Color(0xFF1F5FB0), Color(0xFF9CC3F5)),
    PURPLE(Color(0xFF6B45A8), Color(0xFFCDB4F2)),
    ORANGE(Color(0xFF9A4B00), Color(0xFFFFB67A)),
    RED(Color(0xFFB3261E), Color(0xFFF5A9A3)),
    /** The one of the text. */
    PLAIN(null, null),
}

/** With its light shade, for what is dark behind, and its dark one. */
@Serializable
enum class WidgetText(internal val light: Color?, internal val dark: Color?) {
    AUTO(null, null),
    WHITE(Color.White, Color.White),
    BLACK(Color.Black, Color.Black),
    WALLPAPER(null, null),
    GREEN(Color(0xFFC4EBDF), Color(0xFF0E4A3D)),
    BLUE(Color(0xFFCFE1FA), Color(0xFF123F7A)),
    PURPLE(Color(0xFFE4D8FA), Color(0xFF47287A)),
    ORANGE(Color(0xFFFFDDC2), Color(0xFF6B3300)),
}

private fun nameOf(text: WidgetText) = when (text) {
    WidgetText.AUTO -> t("Automático", "Automatic")
    WidgetText.WHITE -> t("Blanco", "White")
    WidgetText.BLACK -> t("Negro", "Black")
    WidgetText.WALLPAPER -> t("Del fondo de pantalla", "From the wallpaper")
    WidgetText.GREEN -> t("Verde", "Green")
    WidgetText.BLUE -> t("Azul", "Blue")
    WidgetText.PURPLE -> t("Morado", "Purple")
    WidgetText.ORANGE -> t("Naranja", "Orange")
}

private fun nameOf(background: WidgetBackground) = when (background) {
    WidgetBackground.SYSTEM -> t("Como el teléfono", "Like the phone")
    WidgetBackground.LIGHT -> t("Claro", "Light")
    WidgetBackground.DARK -> t("Oscuro", "Dark")
    WidgetBackground.WALLPAPER -> t("Del fondo de pantalla", "From the wallpaper")
    WidgetBackground.GREEN -> t("Verde", "Green")
    WidgetBackground.BLUE -> t("Azul", "Blue")
    WidgetBackground.PURPLE -> t("Morado", "Purple")
    WidgetBackground.BROWN -> t("Marrón", "Brown")
}

private fun nameOf(accent: WidgetAccent) = when (accent) {
    WidgetAccent.APP -> t("El de la app", "The one of the app")
    WidgetAccent.GREEN -> t("Verde", "Green")
    WidgetAccent.WALLPAPER -> t("Del fondo de pantalla", "From the wallpaper")
    WidgetAccent.BLUE -> t("Azul", "Blue")
    WidgetAccent.PURPLE -> t("Morado", "Purple")
    WidgetAccent.ORANGE -> t("Naranja", "Orange")
    WidgetAccent.RED -> t("Rojo", "Red")
    WidgetAccent.PLAIN -> t("Como el texto", "Like the text")
}

/** What the phone says of its wallpaper. Null where it does not say it. */
data class PhoneColors(
    /** The main one of the picture. */
    val wallpaper: Color? = null,
    /** Whether nearly all of it is light enough for black letters. */
    val isLight: Boolean? = null,
    val lightAccent: Color? = null,
    val darkAccent: Color? = null,
    val lightBackground: Color? = null,
    val darkBackground: Color? = null,
    val app: Accent = Accent.TERRACOTTA,
)

data class WidgetColors(
    val background: Color,
    val ink: Color,
    val quiet: Color,
    val accent: Color,
    val line: Color,
    /** The shadow around letters and drawings, when what is behind them cannot be known. */
    val halo: Color? = null,
) {
    /** For the titles of the groups. A pale colour with a shadow is harder to read than white. */
    val title: Color get() = if (halo == null) accent else ink
}

private val DarkInk = Color(0xFF17211E)
private val LightInk = Color(0xFFF1F6F4)

internal fun contrast(a: Color, b: Color): Float {
    val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
    return (high + 0.05f) / (low + 0.05f)
}

private fun WidgetLook.background(isDark: Boolean, phone: PhoneColors): Color =
    (if (isDark) background.dark else background.light) ?: (if (isDark) phone.darkBackground else phone.lightBackground)
        ?: (if (isDark) WidgetBackground.SYSTEM.dark else WidgetBackground.SYSTEM.light)!!

/** With the wallpaper as if it were all of its main colour, which is all that the phone says of it. */
private fun WidgetLook.seen(isDark: Boolean, phone: PhoneColors): Color =
    background(isDark, phone).copy(alpha = opacity.coerceIn(0, 100) / 100f).compositeOver(phone.wallpaper ?: Color.Gray)

private fun best(options: List<Color>, over: Color) = options.maxBy { contrast(it, over) }

private fun WidgetLook.textShades(phone: PhoneColors): List<Color>? = when (text) {
    WidgetText.AUTO -> null
    WidgetText.WALLPAPER -> listOfNotNull(phone.lightAccent, phone.darkAccent).ifEmpty { null }
    else -> listOf(text.light!!, text.dark!!)
}

/** Whether letters could be lost over what is behind: a picture that shows through, or a colour chosen too much like the background. */
private fun WidgetLook.needsHalo(phone: PhoneColors) = opacity < SOLID || listOf(false, true).any { isDark ->
    val seen = seen(isDark, phone)
    textShades(phone)?.let { contrast(best(it, seen), seen) < 3f } == true
}

/**
 * The background is what the person chose. The rest gives way to be readable: with a background
 * that lets the wallpaper through, what counts is what is seen, and not what was chosen. No app may
 * see which part of the picture is behind, so then everything has a shadow that is enough by itself.
 */
fun WidgetLook.colors(isDark: Boolean, phone: PhoneColors): WidgetColors {
    val chosen = background(isDark, phone)
    val part = opacity.coerceIn(0, 100) / 100f
    val seen = seen(isDark, phone)
    val hasHalo = needsHalo(phone)
    // With something halfway behind, only pure black or white can be read.
    val automatic = when {
        // Without a background the picture decides. If it has a bit of everything, white, as the names of the apps.
        hasHalo && part < 0.3f && phone.isLight != null -> if (phone.isLight) Color.Black else Color.White
        hasHalo -> best(listOf(Color.Black, Color.White), seen)
        else -> best(listOf(DarkInk, LightInk), seen).takeIf { contrast(it, seen) >= 4.5f } ?: best(listOf(Color.Black, Color.White), seen)
    }
    // The shade of a colour that goes with a shadow is the one furthest from it.
    val ink = textShades(phone)?.let { shades -> best(shades, if (hasHalo) opposite(automatic) else seen) } ?: automatic
    val behind = if (hasHalo) opposite(ink) else seen
    // Over a picture, greys are lost before the rest.
    val quiet = lerp(ink, seen, 0.3f).takeIf { !hasHalo && part >= 0.7f && contrast(it, seen) >= 4.5f } ?: ink
    val ofApp = listOf(WidgetAccent.APP.light!!, WidgetAccent.APP.dark!!).map { it.turnedTo(phone.app) }
    val accents = when (accent) {
        WidgetAccent.APP -> ofApp
        WidgetAccent.PLAIN -> listOf(ink)
        WidgetAccent.WALLPAPER -> listOfNotNull(phone.lightAccent, phone.darkAccent).ifEmpty { ofApp }
        else -> listOf(accent.light!!, accent.dark!!)
    }
    return WidgetColors(
        chosen.copy(alpha = part), ink, quiet, best(accents, behind).takeIf { contrast(it, behind) >= 3f } ?: ink,
        ink.copy(alpha = if (hasHalo) 0.35f else 0.18f), if (hasHalo) behind else null,
    )
}

private fun opposite(color: Color) = if (color.luminance() > 0.18f) Color.Black else Color.White

/** From here on, the background is enough for what is on it to be read. */
private const val SOLID = 60

/** The widgets on the home screen, and how each one looks. */
interface WidgetControl {
    /** By their number, in the order in which they were placed. */
    val looks: Map<Int, WidgetLook>
    fun change(id: Int, look: WidgetLook)
    val phoneColors: PhoneColors
}

@Composable
fun WidgetLookScreen(ui: Ui, id: Int) = Page(ui, t("Aspecto del widget", "Look of the widget")) {
    val control = ui.platform.widgets ?: return@Page
    val look = control.looks[id] ?: WidgetLook()
    fun save(new: WidgetLook) = control.change(id, new)
    Preview(look, control.phoneColors.copy(app = ui.store.accent), ui.store.look.isDark())
    NewBlock()
    SwitchRow(t("Con grupos", "With groups"), t("Con los mismos títulos que Hoy. Toca un título para cerrarlo o abrirlo.", "With the same titles as Today. Touch a title to close it or open it."), look.groups) { save(look.copy(groups = it)) }
    SwitchRow(t("Filas más juntas", "Closer rows"), t("Caben más, pero cuesta más acertar con el dedo.", "More of them fit, but they are harder to touch."), look.isTight) { save(look.copy(isTight = it)) }
    GroupHeader(t("Opacidad del fondo", "Opacity of the background"), "${look.opacity} %")
    Slider(
        look.opacity.toFloat(), { save(look.copy(opacity = (it / STEP).roundToInt() * STEP)) },
        Modifier.padding(horizontal = 20.dp).semantics { contentDescription = t("Opacidad del fondo", "Opacity of the background") },
        valueRange = 0f..100f, steps = 100 / STEP - 1,
    )
    if (look.opacity < SOLID) {
        Hint(t("La letra lleva una sombra para leerse sobre cualquier parte de la foto. Con más opacidad no hace falta.", "The letters have a shadow, to be read over any part of the picture. With more opacity it is not needed."))
    }
    GroupHeader(t("Color de la letra", "Colour of the letters"), null)
    Choices(WidgetText.entries.map { it to nameOf(it) }, { it == look.text }) { save(look.copy(text = it)) }
    GroupHeader(t("Color del fondo", "Colour of the background"), null)
    Choices(WidgetBackground.entries.map { it to nameOf(it) }, { it == look.background }) { save(look.copy(background = it)) }
    GroupHeader(t("Color de los detalles", "Colour of the details"), null)
    Choices(WidgetAccent.entries.map { it to nameOf(it) }, { it == look.accent }) { save(look.copy(accent = it)) }
}

private const val STEP = 10

@Composable
private fun Preview(look: WidgetLook, phone: PhoneColors, isDark: Boolean) {
    val main = phone.wallpaper ?: Color.Gray
    Box(
        // A picture has light and dark parts, and the letters have to be read over both.
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            .background(Brush.horizontalGradient(listOf(lerp(main, Color.Black, 0.6f), main, lerp(main, Color.White, 0.85f))), MaterialTheme.shapes.large)
            .padding(20.dp)
            .clearAndSetSemantics { contentDescription = t("Muestra del widget", "Sample of the widget") },
    ) { WidgetSample(look, look.colors(isDark, phone)) }
}

@Composable
internal fun WidgetSample(look: WidgetLook, colors: WidgetColors) {
    val space = if (look.isTight) 4.dp else 10.dp
    val style = TextStyle(shadow = colors.halo?.let { Shadow(it, blurRadius = with(LocalDensity.current) { 2.5.dp.toPx() }) })
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row {
            Text(t("Hoy · 2", "Today · 2"), Modifier.weight(1f), color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, style = style)
            Text("+", color = colors.accent, fontSize = 20.sp, style = style)
        }
        if (look.groups) {
            Text("${usualName(Importance.ESSENTIAL)} · 2", Modifier.padding(top = 6.dp), color = colors.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, style = style)
        }
        for ((name, note) in listOf(t("Regar las plantas", "Water the plants") to t("5 min", "5 min"), t("Llamar al taller", "Call the garage") to t("desde ayer", "since yesterday"))) {
            Row(Modifier.fillMaxWidth().padding(vertical = space), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    if (colors.halo != null) Box(Modifier.size(22.dp).border(4.dp, colors.halo.copy(alpha = 0.5f), CircleShape))
                    Box(Modifier.size(20.dp).border(2.dp, colors.accent, CircleShape))
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(name, color = colors.ink, fontSize = 15.sp, style = style)
                    Text(note, color = colors.quiet, fontSize = 12.sp, style = style)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
        }
    }
}
