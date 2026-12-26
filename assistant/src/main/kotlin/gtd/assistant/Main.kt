// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.assistant

import gtd.sync.Account
import gtd.sync.NextcloudLogin
import gtd.sync.Problem
import gtd.sync.Sync
import gtd.sync.SyncException
import java.io.File
import java.io.PrintStream
import java.security.SecureRandom
import java.util.Base64
import kotlin.system.exitProcess

private const val VERSION = "1"

private const val HELP = """urdimbre-assistant: lets an assistant on this computer read your data and suggest changes.

  connect [address [FOLDER]]
                           connect with a Nextcloud, through the browser
  connect --webdav ADDRESS USER [FOLDER]
                           connect with another WebDAV server
                           The folder is found by itself if it is not said.
  mcp                      what the assistant runs (Model Context Protocol)
  api [port]               the same for your own scripts, only inside this computer
  hide NAME | show NAME    keep an area or a project from the assistant, or stop doing it
  hide inbox | show inbox  the same with the inbox
  post-quantum required    do not talk to a server without post-quantum connections;
                           with "optional", they are used only if the server can
  status                   what is connected and what is hidden
  disconnect               delete everything from this computer

What the assistant reads goes to whoever runs it, without encryption.
An assistant that can run commands or read any file on this computer is not held by these limits."""

fun main(arguments: Array<String>) {
    val session = Session(home())
    try {
        when (arguments.firstOrNull()) {
            "connect" -> connect(session, arguments.drop(1))
            "mcp" -> mcp(session)
            "api" -> api(session, arguments.getOrNull(1)?.toIntOrNull() ?: 8765)
            "hide" -> hide(session, arguments.drop(1).joinToString(" "), true)
            "show" -> hide(session, arguments.drop(1).joinToString(" "), false)
            "post-quantum" -> requirePostQuantum(session, arguments.getOrNull(1))
            "status" -> status(session)
            "disconnect" -> {
                session.forget()
                println("Done. What you had hidden will still be hidden if you connect again. If you used Nextcloud, remove this computer in its settings, in Security.")
            }
            else -> println(HELP)
        }
    } catch (e: SyncException) {
        stop("It did not work: ${explain(e.problem)}.")
    } catch (e: ToolException) {
        stop(e.message.orEmpty())
    }
}

private fun stop(why: String): Nothing {
    System.err.println(why)
    exitProcess(1)
}

private fun home(): File {
    System.getenv("URDIMBRE_ASSISTANT_HOME")?.let { return File(it) }
    val user = System.getProperty("user.home")
    val base = when {
        System.getProperty("os.name").startsWith("Windows") -> {
            // The roaming folder, where it was before, can be copied to other computers with the key inside.
            val roaming = System.getenv("APPDATA") ?: "$user/AppData/Roaming"
            if (File(roaming, "urdimbre-assistant/secret.json").exists()) roaming else System.getenv("LOCALAPPDATA") ?: "$user/AppData/Local"
        }
        System.getProperty("os.name").startsWith("Mac") -> "$user/Library/Application Support"
        else -> System.getenv("XDG_DATA_HOME")?.ifEmpty { null } ?: "$user/.local/share"
    }
    return File(base, "urdimbre-assistant")
}

private fun askSecret(question: String): String {
    val console = System.console() ?: stop("Run this in a terminal.")
    return console.readPassword("%s: ", question)?.concatToString()?.trim() ?: stop("Cancelled.")
}

private fun ask(question: String): String {
    print("$question: ")
    return readlnOrNull()?.trim()?.ifEmpty { null } ?: stop("Cancelled.")
}

private fun connect(session: Session, arguments: List<String>) {
    if (session.isConnected && !session.needsConnecting) stop("This computer is already connected. To change it, disconnect first.")
    val folder = arguments.getOrNull(if (arguments.firstOrNull() == "--webdav") 3 else 1)?.trim('/')
    val account = if (arguments.firstOrNull() == "--webdav") {
        val address = arguments.getOrNull(1) ?: ask("Address of the WebDAV folder")
        val user = arguments.getOrNull(2) ?: ask("User")
        Account(address, user, askSecret("Password of the server"), folder ?: Sync.OWN_FOLDER)
    } else {
        val login = NextcloudLogin.start(arguments.firstOrNull() ?: ask("Address of your Nextcloud"), "Urdimbre assistant")
        println("Open this address in the browser and accept there:\n\n  ${login.browserUrl}\n\nWaiting…")
        var accepted: Account? = null
        while (accepted == null) {
            Thread.sleep(2000)
            accepted = try {
                login.finish(folder ?: Sync.OWN_FOLDER)
            } catch (e: SyncException) {
                // The person may take a while, and the network come and go.
                if (e.problem != Problem.Offline) throw e
                null
            }
        }
        accepted
    }
    session.use { _, sync ->
        val found = whereTheDataAre(sync, account, isSure = folder != null)
            ?: stop(if (folder == null) "There are no data of the app in that server. Connect the phone first, or say the folder." else "That folder has no data. The app says which one it is, in Synchronisation and copies.")
        println("The data are in the folder ${found.folder}.")
        val problem = sync.join(found, askSecret("Encryption password, the one of the app")).problem
        if (sync.status.account == null) stop("It did not work: ${problem?.let(::explain)}.")
        println(if (problem == null) "Connected." else "Connected, although ${explain(problem)}.")
    }
    status(session)
    println("The assistant can now read everything that you do not hide. To hide an area: urdimbre-assistant hide NAME")
    println("If it can also run commands on this computer or read any file, it could skip that and the need for your approval. See docs/assistant.md.")
}

/** [account], in the folder that has the data. The person may have taken them out of the usual one with the phone. */
internal fun whereTheDataAre(sync: Sync, account: Account, isSure: Boolean): Account? {
    if (sync.hasData(account).getOrThrow()) return account
    // The app makes its own folder inside the one that is chosen, and here it can be said either way.
    val inside = account.copy(folder = "${account.folder}/${Sync.OWN_FOLDER}")
    if (isSure) return inside.takeIf { sync.hasData(it).getOrThrow() }
    return sync.find(account).getOrThrow()?.let { account.copy(folder = it) }
}

private fun mcp(session: Session) {
    val out = PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), false, Charsets.UTF_8)
    // Anything else that is printed must not get mixed with the messages.
    System.setOut(System.err)
    val mcp = Mcp(VERSION, session::call)
    for (line in System.`in`.bufferedReader(Charsets.UTF_8).lineSequence()) {
        if (line.isBlank()) continue
        out.print(mcp.answer(line)?.plus("\n") ?: continue)
        out.flush()
    }
}

private fun api(session: Session, port: Int) {
    val new = ByteArray(32).also(SecureRandom()::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
    session.change { it.copy(token = it.token ?: new) }
    val token = session.settings.token!!
    val api = LocalApi(port, token, session::call)
    println("Listening on http://127.0.0.1:${api.port}/v1 until you press Ctrl+C.\nAuthorization: Bearer $token")
    Thread.currentThread().join()
}

private fun hide(session: Session, name: String, isHidden: Boolean) {
    if (name.equals("inbox", ignoreCase = true)) {
        session.change { it.copy(privateInbox = isHidden) }
    } else {
        val data = session.use { db, _ -> db.snapshot }
        val found = (data.areas.values.map { it.id to it.name } + data.projects.values.map { it.id to it.name })
            .filter { it.first == name || it.second.equals(name, ignoreCase = true) }.map { it.first }
        if (found.isEmpty()) throw ToolException("There is no area or project called $name.")
        session.change { it.copy(privatePlaces = if (isHidden) it.privatePlaces + found else it.privatePlaces - found.toSet()) }
    }
    status(session)
}

private fun requirePostQuantum(session: Session, answer: String?) {
    if (answer != "required" && answer != "optional") stop("Say required or optional.")
    session.change { it.copy(requiresPostQuantum = answer == "required") }
    println("Post-quantum connections: $answer.")
}

private fun status(session: Session) {
    if (!session.isConnected) return println("Not connected.")
    session.use { db, sync ->
        val status = sync.status
        println("Connected to ${status.account?.server}, folder ${status.account?.folder}.")
        status.lastSuccess?.let { println("Up to date: ${java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0)}") }
        status.problem?.let { println("The last time, ${explain(it)}.") }
        val hidden = session.settings.privatePlaces.map { db.snapshot.place(it)?.name ?: "something already deleted" } + listOfNotNull("the inbox".takeIf { session.settings.privateInbox })
        if (!status.isKeyPostQuantum) println("The key of the data is from before post-quantum encryption. It can be strengthened in the app, in Synchronisation and copies.")
        println("Post-quantum connections: ${if (session.settings.requiresPostQuantum) "required" else "optional"}.")
        println("Hidden from the assistant: ${hidden.ifEmpty { listOf("nothing") }.joinToString()}.")
    }
}
