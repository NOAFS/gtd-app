// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.desktop

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import gtd.ui.t
import java.awt.Frame
import java.awt.SystemTray
import java.awt.Taskbar
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** The notifications of the system, which keeps them quiet when the person has asked for that. Any call can come from any thread. */
interface Notices : AutoCloseable {
    val isPossible: Boolean

    /** Shows one, instead of the one with the same [id] if it is still there. */
    fun show(id: String, title: String, text: String?, canBeDone: Boolean)

    /** Takes it away, where the system lets. */
    fun hide(id: String)

    /** Somebody has touched the one with that id, or its button «Done». They come on other threads. */
    var onOpen: (String) -> Unit
    var onDone: (String) -> Unit
}

fun systemNotices(): Notices = if (isWindows) WindowsNotices() else LinuxNotices()

/**
 * Those of Windows, which only come from an icon beside the clock. It appears with the first one. They have no button,
 * and touching one does not say which it was, so the last one opens.
 */
class WindowsNotices : Notices {
    private var icon: TrayIcon? = null

    @Volatile private var last: String? = null
    override var onOpen: (String) -> Unit = {}
    override var onDone: (String) -> Unit = {}
    override val isPossible get() = SystemTray.isSupported()

    override fun show(id: String, title: String, text: String?, canBeDone: Boolean) {
        if (!isPossible) return
        last = id
        SwingUtilities.invokeLater {
            val (first, second) = lines(title, text)
            attempt { (icon ?: newIcon()).displayMessage(first, second, TrayIcon.MessageType.NONE) }
            attempt { callAttention() }
        }
    }

    /** Windows does not keep the ones of these icons in its list, so the window also calls from the taskbar until the person comes back. */
    private fun callAttention() {
        if (!Taskbar.isTaskbarSupported() || !Taskbar.getTaskbar().isSupported(Taskbar.Feature.USER_ATTENTION_WINDOW)) return
        Frame.getFrames().filter { it.isVisible && (!it.isActive || it.state == Frame.ICONIFIED) }.forEach(Taskbar.getTaskbar()::requestWindowUserAttention)
    }

    private fun newIcon(): TrayIcon {
        val image = ImageIO.read(WindowsNotices::class.java.classLoader.getResource("icon.png"))
        val new = TrayIcon(image, "Urdimbre").apply { isImageAutoSize = true }
        new.addActionListener { open() }
        new.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) = open()
        })
        SystemTray.getSystemTray().add(new)
        icon = new
        return new
    }

    private fun open() {
        last?.let { onOpen(it) }
    }

    override fun hide(id: String) = Unit

    override fun close() = SwingUtilities.invokeLater { icon?.let { SystemTray.getSystemTray().remove(it) } }

    internal companion object {
        /** Windows cuts the first line, in bold, at 63 characters, but not the second. */
        fun lines(title: String, text: String?): Pair<String, String> {
            val kind = text ?: t("Aviso", "Reminder")
            return if (title.length <= 63) title to kind else kind to title
        }
    }
}

/** Those of the desktops of Linux, by their common service in D-Bus, with the library that GNOME, KDE and the keyring already use. */
class LinuxNotices : Notices {
    override var onOpen: (String) -> Unit = {}
    override var onDone: (String) -> Unit = {}

    /** The number that the service gave to each one, by its id. */
    private val shown = ConcurrentHashMap<String, Int>()

    /** Null without a session of a desktop. */
    private val bus: Pointer? by lazy { attempt { connect() } }

    /** The library calls it, so it must not be collected. */
    private val listener = object : Gio.Signal {
        override fun invoke(connection: Pointer?, sender: String?, path: String?, face: String?, signal: String?, values: Pointer?, data: Pointer?) {
            attempt { heard(signal ?: return@attempt, values ?: return@attempt) }
        }
    }

    override val isPossible: Boolean
        get() = attempt {
            val answer = call("GetCapabilities", null) ?: return@attempt false
            Gio.library.g_variant_unref(answer)
            true
        } ?: false

    override fun show(id: String, title: String, text: String?, canBeDone: Boolean) {
        val done = if (canBeDone) ", 'done', ${quoted(t("Hecho", "Done"))}" else ""
        val open = quoted(t("Abrir", "Open"))
        val values = "('Urdimbre', uint32 ${shown[id] ?: 0}, '', ${quoted(title)}, ${quoted(text.orEmpty())}, ['default', $open$done], " +
            "{'desktop-entry': <'urdimbre'>, 'category': <'x-urdimbre.reminder'>, 'resident': <true>}, -1)"
        // A resident one stays after being touched, and it is the program that takes it away.
        attempt {
            val answer = call("Notify", values) ?: return@attempt
            val number = Gio.library.g_variant_get_child_value(answer, NativeLong(0))
            shown[id] = Gio.library.g_variant_get_uint32(number)
            Gio.library.g_variant_unref(number)
            Gio.library.g_variant_unref(answer)
        }
    }

    override fun hide(id: String) {
        val number = shown.remove(id) ?: return
        attempt { call("CloseNotification", "(uint32 ${number.toUInt()},)")?.let(Gio.library::g_variant_unref) }
    }

    override fun close() = shown.keys.toList().forEach(::hide)

    private fun heard(signal: String, values: Pointer) {
        val number = Gio.library.g_variant_get_child_value(values, NativeLong(0)).let { child ->
            Gio.library.g_variant_get_uint32(child).also { Gio.library.g_variant_unref(child) }
        }
        val id = shown.entries.firstOrNull { it.value == number }?.key ?: return
        // Another one with this number may come later, and it would not be ours.
        if (signal == "NotificationClosed") return shown.remove(id, number).let {}
        if (signal != "ActionInvoked") return
        val child = Gio.library.g_variant_get_child_value(values, NativeLong(1))
        val action = Gio.library.g_variant_get_string(child, null)
        Gio.library.g_variant_unref(child)
        when (action) {
            "default" -> onOpen(id)
            "done" -> onDone(id)
        }
    }

    /** The answers come on a thread of their own, that lasts as long as the program. */
    private fun connect(): Pointer {
        val gio = Gio.library
        val context = gio.g_main_context_new()
        val connected = java.util.concurrent.CompletableFuture<Pointer>()
        thread(isDaemon = true, name = "notices") {
            try {
                gio.g_main_context_push_thread_default(context)
                val bus = checkNotNull(checking { gio.g_bus_get_sync(SESSION, null, it) })
                // Otherwise it would end the program at once if the session closes, without saving anything.
                gio.g_dbus_connection_set_exit_on_close(bus, false)
                gio.g_dbus_connection_signal_subscribe(bus, SERVICE, SERVICE, null, PATH, null, 0, listener, null, null)
                connected.complete(bus)
                gio.g_main_loop_run(gio.g_main_loop_new(context, false))
            } catch (e: Throwable) {
                connected.completeExceptionally(e)
            }
        }
        return try {
            connected.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw IllegalStateException("There are no notifications: ${e.cause}", e)
        }
    }

    /** [values] are written as GLib writes them. */
    private fun call(method: String, values: String?): Pointer? {
        val gio = Gio.library
        val connection = bus ?: return null
        val given = values?.let { text -> checking { gio.g_variant_parse(null, text, null, null, it) } }
        try {
            return checking { gio.g_dbus_connection_call_sync(connection, SERVICE, PATH, SERVICE, method, given, null, 0, PATIENCE, null, it) }
        } finally {
            given?.let(gio::g_variant_unref)
        }
    }

    private fun <T> checking(work: (PointerByReference) -> T): T {
        val error = PointerByReference()
        val result = work(error)
        // GError: domain, code, message.
        error.value?.let {
            val message = it.getPointer(8).getString(0)
            Gio.library.g_error_free(it)
            error(message)
        }
        return result
    }

    internal companion object {
        private const val SESSION = 2
        private const val PATIENCE = 3_000
        private const val SERVICE = "org.freedesktop.Notifications"
        private const val PATH = "/org/freedesktop/Notifications"

        /** What the person wrote stays as text whatever it has. */
        fun quoted(text: String) = buildString {
            append('\'')
            // Half a pair becomes a question mark, because it could not be written in UTF-8.
            for (c in text.encodeToByteArray().decodeToString()) when {
                c == '\'' || c == '\\' -> append('\\').append(c)
                c.isISOControl() -> append(' ')
                else -> append(c)
            }
            append('\'')
        }
    }
}

@Suppress("FunctionName")
private interface Gio : Library {
    fun g_bus_get_sync(type: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun g_dbus_connection_set_exit_on_close(connection: Pointer, exits: Boolean)
    fun g_dbus_connection_call_sync(
        connection: Pointer, service: String, path: String, face: String, method: String, values: Pointer?, type: Pointer?,
        flags: Int, patience: Int, cancellable: Pointer?, error: PointerByReference,
    ): Pointer?
    fun g_dbus_connection_signal_subscribe(
        connection: Pointer, sender: String?, face: String?, signal: String?, path: String?, first: String?,
        flags: Int, listener: Signal, data: Pointer?, free: Pointer?,
    ): Int
    fun g_main_context_new(): Pointer
    fun g_main_context_push_thread_default(context: Pointer)
    fun g_main_loop_new(context: Pointer, isRunning: Boolean): Pointer
    fun g_main_loop_run(loop: Pointer)
    fun g_variant_parse(type: Pointer?, text: String, limit: Pointer?, end: Pointer?, error: PointerByReference): Pointer?
    fun g_variant_get_child_value(value: Pointer, index: NativeLong): Pointer
    fun g_variant_get_uint32(value: Pointer): Int
    fun g_variant_get_string(value: Pointer, length: Pointer?): String
    fun g_variant_unref(value: Pointer)
    fun g_error_free(error: Pointer)

    interface Signal : Callback {
        fun invoke(connection: Pointer?, sender: String?, path: String?, face: String?, signal: String?, values: Pointer?, data: Pointer?)
    }

    /** It lasts as long as the program: GLib crashes if it is unloaded and loaded again. */
    companion object {
        private const val RTLD_LAZY = 0x1
        private const val RTLD_NODELETE = 0x1000

        val library: Gio by lazy {
            Native.load(
                "libgio-2.0.so.0", Gio::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8", Library.OPTION_OPEN_FLAGS to (RTLD_LAZY or RTLD_NODELETE)),
            )
        }
    }
}
