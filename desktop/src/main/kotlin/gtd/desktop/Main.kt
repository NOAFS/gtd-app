// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.NativeLibrary
import gtd.ui.App
import gtd.ui.AppTheme
import gtd.ui.Language
import gtd.ui.Look
import gtd.ui.Navigator
import gtd.ui.Notice
import gtd.ui.Route
import gtd.ui.Tab
import gtd.ui.t
import java.awt.Frame
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File
import java.io.FileOutputStream
import java.io.PrintStream
import java.util.Locale
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

private const val CAPTURE = "--capture"

/** The screens are made for a phone. In a wide window they stay in the middle, easy to read. */
private val WIDEST = 720.dp

fun main(arguments: Array<String>) {
    val home = Home.usual()
    val turn = Turn.take(home, arguments.joinToString(" ")) ?: return
    if (System.getenv("GTD_HOME") == null) writeLogIn(home.file("log.txt"))
    // Who has the computer in another language of Spain also reads Spanish better than English.
    Language.isSpanish = Locale.getDefault().language in setOf("es", "ca", "gl", "eu", "ast", "an", "oc")
    Language.isOnComputer = true
    home.file(Turn.SHOW).delete()
    val size = home.file("window").takeIf { it.exists() }?.readText().orEmpty().split(' ').mapNotNull { it.toIntOrNull() }
    val nav = Navigator()
    if (CAPTURE in arguments) nav.open(Route.Capture())

    application(exitProcessOnExit = false) {
        val state = rememberWindowState(
            position = WindowPosition(Alignment.Center),
            size = if (size.size == 2) DpSize(size[0].dp, size[1].dp) else DpSize(480.dp, 820.dp),
        )
        var program by remember { mutableStateOf<Result<Program>?>(null) }
        var frame by remember { mutableStateOf<Frame?>(null) }
        var isClosing by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            program = withContext(Dispatchers.IO) {
                runCatching {
                    trustWhatTheSystemTrusts(home)
                    Program(home)
                }.onFailure { println("The data cannot be opened: ${it.stackTraceToString()}") }
            }
        }
        // The system takes a little for the frame. If that were kept, the window would shrink each time.
        var given by remember { mutableStateOf(state.size) }
        LaunchedEffect(Unit) {
            delay(1_500)
            given = state.size
        }
        LaunchedEffect(isClosing, program) {
            if (!isClosing) return@LaunchedEffect
            val open = program ?: return@LaunchedEffect
            withContext(Dispatchers.IO) {
                val shape = "${state.size.width.value.toInt()} ${state.size.height.value.toInt()}"
                if (state.placement == WindowPlacement.Floating && state.size != given) runCatching { home.write("window", shape.encodeToByteArray()) }.onFailure { println(it) }
                open.getOrNull()?.close()
            }
            exitApplication()
        }
        LaunchedEffect(Unit) {
            val show = home.file(Turn.SHOW)
            while (true) {
                delay(300)
                // Too late for this window. The program that asks opens its own when this one ends.
                if (isClosing) return@LaunchedEffect
                if (!show.exists()) continue
                val asked = runCatching { show.readText() }.getOrDefault("")
                show.delete()
                if (CAPTURE in asked) nav.open(Route.Capture())
                state.isMinimized = false
                frame?.toFront()
            }
        }

        Window(
            onCloseRequest = { isClosing = true },
            state = state,
            // It goes at once, although the last changes may still be on their way.
            visible = !isClosing,
            title = "GTD",
            icon = remember { BitmapPainter(Image.makeFromEncoded(resourceBytes("icon.png")).toComposeImageBitmap()) },
            onKeyEvent = { shortcut(it, nav) },
        ) {
            LaunchedEffect(Unit) {
                frame = window
                window.minimumSize = java.awt.Dimension(360, 480)
                window.addWindowFocusListener(object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) {
                        program?.getOrNull()?.let {
                            it.store.refreshDay()
                            it.background.opened()
                        }
                    }

                    override fun windowLostFocus(e: WindowEvent?) = Unit
                })
            }
            AppTheme(program?.getOrNull()?.store?.look ?: Look.SYSTEM) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Alignment.TopCenter) {
                    val focus = LocalFocusManager.current
                    Box(Modifier.widthIn(max = WIDEST).fillMaxHeight().onPreviewKeyEvent { goOn(it, focus) }) {
                        program?.fold({ Ready(it, nav) { frame } }, { Failed(it) })
                    }
                }
            }
        }
    }
    turn.end()
    // Something that was still waiting for the network must not keep the program alive.
    skipGoodbyes()
    exitProcess(0)
}

/**
 * On Linux, when a program ends, the drawing library waits for its turn with the screen. Now and then
 * a thread that Java has already stopped has it, and the program would stay in memory for ever, without
 * a window. By then everything is saved, so the libraries are not told: the last thing asked of the
 * system is the first that it does.
 */
private fun skipGoodbyes() {
    if (isWindows) return
    try {
        val system = NativeLibrary.getInstance("c")
        system.getFunction("on_exit").invokeInt(arrayOf(system.getFunction("_exit"), null))
    } catch (e: LinkageError) {
        println("The program ends as usual: $e")
    }
}

/** Tab always goes on to the next thing. In long texts it would write a tab, and nobody could leave without a mouse. */
private fun goOn(event: KeyEvent, focus: FocusManager): Boolean {
    if (event.key != Key.Tab || event.isCtrlPressed || event.isAltPressed) return false
    if (event.type == KeyEventType.KeyDown) focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
    return true
}

/** What nothing on the screen has used. */
private fun shortcut(event: KeyEvent, nav: Navigator): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when {
        event.key == Key.Escape || event.isAltPressed && event.key == Key.DirectionLeft -> if (nav.canGoBack) nav.back() else return false
        !event.isCtrlPressed || event.isAltPressed -> return false
        event.key == Key.N -> nav.open(Route.Capture())
        event.key == Key.F -> nav.open(Route.Search)
        event.key == Key.One -> nav.open(Tab.TODAY)
        event.key == Key.Two -> nav.open(Tab.NEXT)
        event.key == Key.Three -> nav.open(Tab.AREAS)
        event.key == Key.Four -> nav.open(Tab.REVIEW)
        else -> return false
    }
    return true
}

@Composable
private fun Ready(program: Program, nav: Navigator, frame: () -> Frame?) {
    val platform = remember(program) { DesktopPlatform(ServerSync(program.sync, program.background), frame) }
    var address by remember { mutableStateOf<String?>(null) }
    val browser = remember { Browser { address = it } }
    CompositionLocalProvider(LocalUriHandler provides browser) { App(program.store, nav, platform) }
    address?.let {
        Notice(
            t("No se ha podido abrir el navegador", "The browser could not be opened"),
            t("Se ha copiado la dirección. Pégala en tu navegador:", "The address has been copied. Paste it in your browser:") + "\n\n$it",
        ) { address = null }
        LaunchedEffect(it) { platform.copy(it) }
    }
    var isToldAbout by remember { mutableStateOf(program.recoveredFrom == null) }
    if (isToldAbout) return
    Notice(
        t("Se ha recuperado una copia", "A copy has been recovered"),
        if (program.recoveredFrom!!.year == 1970) {
            t(
                "El archivo con tus datos estaba dañado y no había ninguna copia. Se ha guardado aparte. Si sincronizas, todo volverá.",
                "The file with your data was damaged and there was no copy. It has been kept aside. If you synchronise, everything will come back.",
            )
        } else {
            t(
                "El archivo con tus datos estaba dañado. Se usa la copia del ${program.recoveredFrom}. Lo que hicieras después volverá al sincronizar, si lo tienes activado.",
                "The file with your data was damaged. The copy of ${program.recoveredFrom} is in use. What you did later will come back when synchronising, if it is on.",
            )
        },
    ) { isToldAbout = true }
}

@Composable
private fun Failed(error: Throwable) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Text(
        t("No se pueden abrir tus datos. Siguen en este ordenador, sin tocar.", "Your data cannot be opened. They are still on this computer, untouched.") +
            "\n\n${error.message}",
        Modifier.padding(32.dp),
        color = MaterialTheme.colorScheme.onBackground,
    )
}

private fun resourceBytes(name: String) = Home::class.java.classLoader.getResourceAsStream(name)!!.use { it.readBytes() }

/** Without a terminal, this is the only trace of what goes wrong. Each time starts again. */
private fun writeLogIn(file: File) {
    val out = PrintStream(FileOutputStream(file), true, Charsets.UTF_8)
    System.setOut(out)
    System.setErr(out)
}
