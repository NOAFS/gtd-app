// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.sun.jna.Function
import gtd.ui.App
import gtd.ui.AppTheme
import gtd.ui.Centered
import gtd.ui.Language
import gtd.ui.Look
import gtd.ui.Navigator
import gtd.ui.Notice
import gtd.ui.NotingInWidget
import gtd.ui.Readable
import gtd.ui.Route
import gtd.ui.StartLock
import gtd.ui.Tab
import gtd.ui.ZoomControl
import gtd.ui.Zoomed
import gtd.ui.step
import gtd.ui.t
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

private const val CAPTURE = "--capture"

fun main(arguments: Array<String>) {
    if (!isWindows) followTheWindowManager()
    val home = Home.usual()
    val turn = Turn.take(home, arguments.joinToString(" ")) ?: return
    if (System.getenv("URDIMBRE_HOME") == null) writeLogIn(home.file("log.txt"))
    val language = DesktopLanguage(home)
    val zoom = DesktopZoom(home)
    val updates = Updates(home)
    Language.isOnComputer = true
    home.file(Turn.SHOW).delete()
    val size = home.file("window").takeIf { it.exists() }?.readText().orEmpty().split(' ').mapNotNull { it.toIntOrNull() }
    val nav = Navigator()
    if (CAPTURE in arguments) nav.open(Route.Capture())

    application(exitProcessOnExit = false) {
        val state = rememberWindowState(
            position = WindowPosition(Alignment.Center),
            size = if (size.size == 2) DpSize(size[0].dp, size[1].dp) else roomy(),
        )
        var program by remember { mutableStateOf<Result<Program>?>(null) }
        val door = remember { DataKey(home) }
        val renewal = remember { Renewal(home, door) }
        val everything = rememberCoroutineScope()
        // How changing the key has ended, to say it.
        var isRenewed by remember { mutableStateOf<Boolean?>(null) }
        // What to ask for before the data can be opened.
        var asks by remember { mutableStateOf<Asks?>(null) }
        var frame by remember { mutableStateOf<Frame?>(null) }
        var isClosing by remember { mutableStateOf(false) }

        fun opened(key: ByteArray) = runCatching { Program(home, key = key) }.onFailure { println("The data cannot be opened: ${it.stackTraceToString()}") }
        suspend fun start() {
            asks = null
            withContext(Dispatchers.IO) {
                runCatching {
                    trustWhatTheSystemTrusts(home)
                    renewal.finish()
                    door.openOrCreate()
                }.fold({ if (it == null) asks = Asks.PASSWORD else program = opened(it) }) {
                    println("The key cannot be read: ${it.stackTraceToString()}")
                    if (it is KeyLost) asks = Asks.LOST_KEY else program = Result.failure(it)
                }
            }
        }
        LaunchedEffect(Unit) { start() }

        /** The screens go while it lasts, because there is nothing open. */
        fun renew(old: Program, password: String?) {
            program = null
            everything.launch {
                program = withContext(Dispatchers.IO) {
                    runCatching { old.renewKey(renewal, password) }.fold({ new ->
                        isRenewed = new != null
                        opened(new ?: old.key)
                    }) { Result.failure(it) }
                }
            }
        }
        // The system takes a little for the frame. If that were kept, the window would shrink each time.
        var given by remember { mutableStateOf(state.size) }
        LaunchedEffect(Unit) {
            delay(1_500)
            given = state.size
        }
        LaunchedEffect(isClosing, program, asks) {
            if (!isClosing) return@LaunchedEffect
            // With a question on the screen there is nothing open.
            val open = program ?: if (asks != null) return@LaunchedEffect exitApplication() else return@LaunchedEffect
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
        LaunchedEffect(program) {
            val open = program?.getOrNull() ?: return@LaunchedEffect
            snapshotFlow { open.reminders.wanted }.collect { wanted ->
                if (wanted == null) return@collect
                open.reminders.wanted = null
                open.store.refreshDay()
                // What is being changed and has not been saved stays in front.
                if (nav.askBeforeLeaving == null) when (wanted) {
                    is DesktopReminders.Wanted.Action -> nav.open(Route.EditAction(wanted.id))
                    DesktopReminders.Wanted.Window -> Unit
                }
                state.isMinimized = false
                frame?.toFront()
            }
        }

        Window(
            onCloseRequest = { isClosing = true },
            state = state,
            // It goes at once, although the last changes may still be on their way.
            visible = !isClosing,
            title = "Urdimbre",
            icon = remember { BitmapPainter(Image.makeFromEncoded(resourceBytes("icon.png")).toComposeImageBitmap()) },
            onKeyEvent = { shortcut(it, nav, zoom) },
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
            AppTheme(program?.getOrNull()?.store?.look ?: Look.SYSTEM) { Zoomed(zoom.percent) {
                val focus = LocalFocusManager.current
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).onPreviewKeyEvent { goOn(it, focus) }) {
                    val open = program
                    val question = asks
                    val scope = rememberCoroutineScope()
                    if (open != null) open.fold({ Ready(it, remember(it) { DesktopLock(door, it.key) { password -> renew(it, password) } }, nav, language, zoom, updates) { frame } }, { Failed(it) })
                    else if (question != null) Readable { Door(question, door, home, { program = withContext(Dispatchers.IO) { opened(it) } }) { scope.launch { start() } } }
                    else Opening()
                    isRenewed?.takeIf { open != null }?.let { yes -> Renewed(yes) { isRenewed = null } }
                }
            } }
        }
    }
    turn.end()
    // Something that was still waiting for the network must not keep the program alive.
    if (!isWindows) endWithin(seconds = 2)
    exitProcess(0)
}

/** The first time: with room for the menu and two screens, if the display has it. */
private fun roomy(): DpSize {
    val room = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull() ?: return DpSize(480.dp, 820.dp)
    return DpSize(minOf(1180, room.width).dp, minOf(820, room.height).dp)
}

/**
 * Java waits for the window manager to put a frame around the window, and until then it ignores the size it is given.
 * Those that place the windows side by side, such as Sway or bspwm, put none: the window filled the screen and the app
 * stayed in a corner. With this it does not wait. With a frame nothing changes. It has to come before the first window,
 * and what the person has set stays.
 */
private fun followTheWindowManager() {
    runCatching { Function.getFunction("c", "setenv").invokeInt(arrayOf<Any>("_JAVA_AWT_WM_NONREPARENTING", "1", 0)) }.onFailure { println("The window may not follow its size: $it") }
}

/**
 * On Linux, now and then, Java and the graphics library wait for each other for ever while the program ends.
 * The window has gone, but the program would stay in memory. With this, the system ends it. The data are already closed.
 */
private fun endWithin(seconds: Int) {
    runCatching { Function.getFunction("c", "alarm").invokeInt(arrayOf(seconds)) }.onFailure { println("There is no alarm: $it") }
}

/** Tab always goes on to the next thing. In long texts it would write a tab, and nobody could leave without a mouse. */
private fun goOn(event: KeyEvent, focus: FocusManager): Boolean {
    if (event.key != Key.Tab || event.isCtrlPressed || event.isAltPressed) return false
    if (event.type == KeyEventType.KeyDown) focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
    return true
}

/** What nothing on the screen has used. */
private fun shortcut(event: KeyEvent, nav: Navigator, zoom: ZoomControl): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when {
        event.key == Key.Escape || event.isAltPressed && event.key == Key.DirectionLeft -> if (nav.canGoBack) nav.back() else return false
        !event.isCtrlPressed || event.isAltPressed -> return false
        event.key == Key.Plus || event.key == Key.Equals || event.key == Key.NumPadAdd -> zoom.step(bigger = true)
        event.key == Key.Minus || event.key == Key.NumPadSubtract -> zoom.step(bigger = false)
        event.key == Key.Zero || event.key == Key.NumPad0 -> zoom.choose(ZoomControl.USUAL)
        event.key == Key.N -> nav.open(Route.Capture())
        event.key == Key.F -> nav.open(Route.Search)
        event.key == Key.One -> nav.open(Tab.TODAY)
        event.key == Key.Two -> nav.open(Tab.CALENDAR)
        event.key == Key.Three -> nav.open(Tab.NEXT)
        event.key == Key.Four -> nav.open(Tab.REVIEW)
        else -> return false
    }
    return true
}

@Composable
private fun Ready(program: Program, lock: StartLock, nav: Navigator, language: DesktopLanguage, zoom: ZoomControl, updates: Updates, frame: () -> Frame?) {
    var address by remember { mutableStateOf<String?>(null) }
    val browser = remember { Browser { address = it } }
    val platform = remember(program) {
        val sync = ServerSync(program.sync, program.tasks, program.connection)
        DesktopPlatform(sync, program.tasks, program.outside, NextcloudCalendar(program.calendars, browser::openUri), program.reminders, language, zoom, updates, lock, frame)
    }
    program.reminders.noting?.let { NotingInWidget(it) { program.reminders.noting = null } }
    LaunchedEffect(updates.isOn) {
        while (updates.isOn) {
            withContext(Dispatchers.IO) { updates.look() }
            delay(Updates.EVERY)
        }
    }
    Column(Modifier.fillMaxSize()) {
        updates.untold?.let { NewVersion(it, { browser.openUri(updates.page) }, updates::leaveForLater) }
        Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalUriHandler provides browser) { App(program.store, nav, platform) } }
    }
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
private fun Renewed(isDone: Boolean, onClose: () -> Unit) = if (isDone) Notice(
    t("Ya no hay clave de recuperación", "There is no recovery key any more"),
    t(
        "Tus datos se han vuelto a cifrar con otra llave. Si apuntaste la clave, ya no los abre: puedes romper el papel. Solo abriría una copia de la carpeta del programa hecha antes de ahora.",
        "Your data have been encrypted again with another key. If you wrote the recovery key down, it does not open them any more: you can tear up the paper. It would only open a copy of the folder of the program made before now.",
    ),
    onClose,
) else Notice(
    t("No se ha podido quitar", "It could not be taken away"),
    t("Tus datos y la clave de recuperación siguen como estaban. Si falta espacio en el disco, libera un poco y vuelve a intentarlo.", "Your data and the recovery key are as they were. If there is no room on the disk, free some and try again."),
    onClose,
)

/** Only seen if it takes long: while the data are encrypted again, or while the keyring asks for its password. */
@Composable
private fun Opening() {
    var isLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1_500)
        isLong = true
    }
    if (isLong) Centered { Text(t("Abriendo tus datos…", "Opening your data…")) }
}

/** Above everything, until the person looks at it or leaves it for later. */
@Composable
private fun NewVersion(version: String, onSee: () -> Unit, onLater: () -> Unit) = Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Hay una versión nueva: $version", "There is a new version: $version"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onLater) { Text(t("Ahora no", "Not now")) }
        TextButton(onSee) { Text(t("Ver", "See")) }
    }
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
