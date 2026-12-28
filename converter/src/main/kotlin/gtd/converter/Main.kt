// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.converter

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.data.Database
import gtd.desktop.Home
import gtd.desktop.trustWhatTheSystemTrusts
import gtd.sync.Account
import gtd.sync.NextcloudLogin
import gtd.sync.Problem
import gtd.sync.RemoteFolder
import gtd.sync.SecretStore
import gtd.sync.Sync
import gtd.sync.SyncException
import gtd.sync.WebDavFolder
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.time.LocalDate
import java.util.Locale
import kotlin.system.exitProcess

private val isSpanish = Locale.getDefault().language in setOf("es", "ca", "gl", "eu")
internal fun t(es: String, en: String) = if (isSpanish) es else en

/** Everything is only in memory: the computer keeps neither the data nor any password. */
class Visit(open: (Account) -> RemoteFolder = { WebDavFolder(it) }) : AutoCloseable {
    val db = Database(BundledSQLiteDriver(), ":memory:", System::currentTimeMillis)
    val sync = Sync(
        db,
        object : SecretStore {
            private var secret: String? = null
            override fun load() = secret
            override fun save(secret: String?) { this.secret = secret }
        },
        open = open,
    )

    override fun close() = db.close()
}

private const val HELP = """urdimbre-converter [address [FOLDER]]
urdimbre-converter --webdav ADDRESS USER [FOLDER]"""

fun main(arguments: Array<String>) {
    if (arguments.any { it == "--help" || it == "-h" }) return println(HELP)
    println(
        t(
            "Urdimbre: pasa la «Cantidad» de tus acciones a «Qué anotar al hacerla».\n" +
                "Antes, actualiza Urdimbre en todos tus aparatos y sincronízalos. Se usa una sola vez.\n",
            "Urdimbre: takes the “Amount” of your actions to “What to note when doing it”.\n" +
                "Before that, update Urdimbre on all your devices and synchronise them. It is used only once.\n",
        ),
    )
    // Those of a home server, which Java does not look at. They are public, and go away at the end.
    val certificates = Files.createTempDirectory("urdimbre-converter").toFile()
    Runtime.getRuntime().addShutdownHook(Thread { certificates.deleteRecursively() })
    trustWhatTheSystemTrusts(Home(certificates, data = certificates))
    try {
        Visit().use { run(it, arguments.toList()) }
    } catch (e: SyncException) {
        stop(explain(e.problem))
    }
}

private fun run(visit: Visit, arguments: List<String>) {
    val (db, sync) = visit.db to visit.sync
    val isWebDav = arguments.firstOrNull() == "--webdav"
    val folder = arguments.getOrNull(if (isWebDav) 3 else 1)?.trim('/')
    val account = if (isWebDav) {
        val address = arguments.getOrNull(1) ?: ask(t("Dirección de la carpeta WebDAV", "Address of the WebDAV folder"))
        val user = arguments.getOrNull(2) ?: ask(t("Usuario", "User"))
        Account(address, user, askSecret(t("Contraseña del servidor", "Password of the server")), folder ?: Sync.OWN_FOLDER)
    } else {
        login(arguments.firstOrNull() ?: ask(t("Dirección de tu Nextcloud", "Address of your Nextcloud")), folder ?: Sync.OWN_FOLDER)
    }
    val found = sync.folderWithData(account, isChosen = folder != null).getOrThrow()
        ?: stop(t("En ese servidor no hay datos de Urdimbre. Si sabes la carpeta, ponla detrás de la dirección.", "There are no data of Urdimbre in that server. If you know the folder, say it after the address."))
    println(t("Tus datos están en la carpeta $found.", "Your data are in the folder $found."))
    val password = askSecret(t("Contraseña de cifrado, la de Urdimbre", "Encryption password, the one of Urdimbre"))
    println(t("Leyendo tus datos…", "Reading your data…"))
    // With something missing, part of it would stay as it was.
    sync.join(account.copy(folder = found), password).problem?.let { stop(explain(it)) }

    val conversion = conversionOf(db, t("Cantidad", "Amount"))
    if (conversion.isEmpty) return println(t("\nNo hay nada que pasar: tus datos ya están bien.", "\nThere is nothing to change: your data are already fine."))
    println(t("\nAcciones con cantidad:", "\nActions with an amount:"))
    conversion.names.ifEmpty { listOf(t("ninguna más", "no more")) }.forEach { println("  - $it") }
    println(t("Veces que las hiciste: ${conversion.marks}\n", "Times that you did them: ${conversion.marks}\n"))
    val yes = t("s", "y")
    if (ask(t("¿Las paso? (s/n)", "Shall I change them? (y/n)")).lowercase().firstOrNull()?.toString() != yes) stop(t("No se ha cambiado nada.", "Nothing has changed."))

    val copy = File("urdimbre-${LocalDate.now()}-${System.currentTimeMillis() / 1000}.age").absoluteFile
    copy.writeBytes(sync.writeCopy(password))
    println(t("Copia de antes, cifrada con tu contraseña: $copy", "Copy of how it was, encrypted with your password: $copy"))
    convert(db, conversion)
    sync.sync().problem?.let { stop(explain(it) + t(" Puede que no se haya guardado. Vuelve a abrir este programa: no repite lo que ya esté hecho.", " It may not have been saved. Open this program again: it does not repeat what is already done.")) }
    println(t("\nHecho. Tus aparatos lo recibirán la próxima vez que sincronicen.", "\nDone. Your devices will receive it the next time they synchronise."))
    if (!isWebDav) println(t("Ya puedes quitar «Urdimbre converter» en tu Nextcloud, en Ajustes, Seguridad.", "You can now remove “Urdimbre converter” in your Nextcloud, in Settings, Security."))
}

private fun login(address: String, folder: String): Account {
    val login = NextcloudLogin.start(address, "Urdimbre converter")
    println(t("Abre esta dirección en el navegador y acepta allí:", "Open this address in the browser and accept there:") + "\n\n  ${login.browserUrl}\n")
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(login.browserUrl)) }
    while (true) {
        Thread.sleep(2000)
        try {
            login.finish(folder)?.let { return it }
        } catch (e: SyncException) {
            // The person may take a while, and the network come and go.
            if (e.problem != Problem.Offline) throw e
        }
    }
}

private fun stop(why: String): Nothing {
    System.err.println("\n$why")
    exitProcess(1)
}

private fun ask(question: String): String {
    print("$question: ")
    return readlnOrNull()?.trim()?.ifEmpty { null } ?: stop(t("Cancelado.", "Cancelled."))
}

private fun askSecret(question: String): String {
    val console = System.console() ?: return ask(question)
    return console.readPassword("%s: ", question)?.concatToString()?.trim() ?: stop(t("Cancelado.", "Cancelled."))
}

private fun explain(problem: Problem): String = when (problem) {
    Problem.Offline, Problem.ServerBusy -> t("No hay conexión con el servidor. Prueba más tarde.", "There is no connection with the server. Try later.")
    Problem.AccessDenied -> t("El servidor no acepta ese usuario y esa contraseña.", "The server does not accept that user and password.")
    Problem.WrongPassword -> t("Esa contraseña de cifrado no abre los datos.", "That encryption password does not open the data.")
    Problem.NotWebDav, Problem.NothingToJoin -> t("En esa dirección no hay datos de Urdimbre.", "There are no data of Urdimbre at that address.")
    Problem.NotSecure -> t("La dirección tiene que empezar por https.", "The address has to start with https.")
    Problem.MissingChanges -> t("Falta por subir algo de otro aparato. Sincronízalos todos y vuelve a probar.", "Something from another device has not been uploaded yet. Synchronise them all and try again.")
    Problem.UpdateNeeded -> t("Hay datos de una versión más nueva de Urdimbre. Usa el conversor que venga con ella.", "There are data from a newer version of Urdimbre. Use the converter that comes with it.")
    else -> t("No ha funcionado: $problem.", "It did not work: $problem.")
}
