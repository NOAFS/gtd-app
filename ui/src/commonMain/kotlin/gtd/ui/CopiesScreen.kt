// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import gtd.core.Edition
import gtd.sync.CopyPlace
import gtd.sync.CopyPlan
import gtd.sync.CopyRate
import gtd.sync.PeriodicCopies
import gtd.sync.Problem

/** One line for Today, only when they have been failing for days. */
fun copiesWarning(status: PeriodicCopies.Status): String? = if (!status.isLate) null else
    status.last?.let { t("Sin copia de seguridad desde el ${moment(it)}", "No backup since ${moment(it)}") }
        ?: t("Todavía no se ha podido hacer ninguna copia de seguridad", "No backup could be made yet")

/** What went wrong with a copy in [place]. The words of the synchronisation would send the person to the wrong place. */
private fun explain(problem: Problem, place: CopyPlace): String = when {
    problem == Problem.NothingToJoin -> t(
        "Ya no estás conectado a ese servidor. Conéctalo otra vez en «Sincronización» o elige otro sitio.",
        "You are no longer connected to that server. Connect it again in “Synchronisation” or choose another place.",
    )
    place is CopyPlace.Server -> explain(problem)
    problem == Problem.AccessDenied -> t(
        "No se puede escribir en la carpeta «${place.shown()}». Puede que ya no exista, o que la tarjeta o el disco no estén puestos. Si no vuelve, elige otra.",
        "It is not possible to write in the folder “${place.shown()}”. It may no longer exist, or the card or the disk may not be in place. If it does not come back, choose another one.",
    )
    problem == Problem.NoSpace -> t("No queda espacio para la copia.", "There is no space left for the copy.")
    problem == Problem.ServerAltersFiles -> t("La copia no ha quedado bien escrita en esa carpeta. Elige otra.", "The copy was not written well in that folder. Choose another one.")
    else -> explain(problem)
}

private fun CopyPlace.shown() = when (this) {
    is CopyPlace.Server -> folder
    is CopyPlace.Device -> name
}

private fun nameOf(place: CopyPlace?) = when (place) {
    null -> t("Elegir", "Choose")
    is CopyPlace.Server -> t("Tu servidor: ", "Your server: ") + place.shown()
    is CopyPlace.Device -> here("Este teléfono: ", "This phone: ") + place.shown()
}

private fun nameOf(rate: CopyRate) = when (rate) {
    CopyRate.DAILY -> t("Cada día", "Every day")
    CopyRate.WEEKLY -> t("Cada semana", "Every week")
    CopyRate.MONTHLY -> t("Cada mes", "Every month")
}

@Composable
fun CopiesScreen(ui: Ui) = Page(ui, t("Copias de seguridad", "Backups")) {
    ui.platform.copies?.let { Periodic(ui, it) }
    ui.platform.sync?.let { FileCopies(ui, it) }
}

@Composable
private fun Periodic(ui: Ui, control: CopiesControl) {
    val sync = ui.platform.sync
    val view = control.view
    val plan = view.plan
    // Until it is on there is nothing to change, so what is chosen waits here.
    var place by remember { mutableStateOf<CopyPlace?>(null) }
    var rate by rememberSaveable { mutableStateOf(CopyRate.WEEKLY) }
    var kept by rememberSaveable { mutableStateOf(4) }
    var isWorking by remember { mutableStateOf(false) }
    var isPlacing by remember { mutableStateOf(false) }
    var isRating by remember { mutableStateOf(false) }
    var isCounting by remember { mutableStateOf(false) }
    var isStopping by remember { mutableStateOf(false) }
    var isChangingPassword by remember { mutableStateOf(false) }

    fun run(done: String?, work: suspend () -> Problem?) {
        isWorking = true
        ui.launch {
            try {
                // What goes wrong stays on the screen.
                if (work() == null && done != null) ui.say(done)
            } finally {
                isWorking = false
            }
        }
    }

    fun choose(new: CopyPlan) = run(if (new.place != plan?.place) t("Copia guardada", "Copy saved") else null) { control.change(new) }

    if (isChangingPassword && plan != null && sync != null) {
        CreatePassword(
            t("Cambiar la contraseña", "Change the password"), sync,
            t("Abrirá las copias que se hagan desde ahora. Las anteriores se siguen abriendo con la de antes.", "It will open the copies made from now on. The earlier ones still open with the one before."),
        ) { password -> control.turnOn(plan, password).also { isChangingPassword = false } }
        QuietButton(t("Cancelar", "Cancel")) { isChangingPassword = false }
        return
    }

    GroupHeader(t("Periódicas", "Periodic"), if (plan == null) t("Apagadas", "Off") else t("Encendidas", "On"))
    if (plan == null) Hint(
        t(
            "Urdimbre deja cada cierto tiempo una copia cifrada con todo fuera de la app, donde tú digas. Sigue ahí aunque la desinstales.",
            "Now and then, Urdimbre leaves an encrypted copy of everything outside the app, where you say. It stays there even if you uninstall it.",
        ),
    ) else {
        Hint(view.last?.let { t("Última copia: ${moment(it)}", "Last copy: ${moment(it)}") } ?: t("Todavía no hay ninguna copia.", "There are no copies yet."))
        view.problem?.takeIf { !isWorking }?.let { Wrong(explain(it, plan.place)) }
    }
    ValueRow(t("Dónde", "Where"), nameOf(plan?.place ?: place)) { if (!isWorking) isPlacing = true }
    ValueRow(t("Cada cuánto", "How often"), nameOf(plan?.rate ?: rate)) { if (!isWorking) isRating = true }
    ValueRow(t("Copias que se guardan", "Copies that are kept"), "${plan?.kept ?: kept}", t("Al hacer una nueva se borra la más antigua.", "Making a new one deletes the oldest.")) { if (!isWorking) isCounting = true }
    if (isWorking) WorkingBar()
    if (plan != null) {
        if (!isWorking) {
            OptionRow(t("Hacer una copia ahora", "Make a copy now")) { run(t("Copia guardada", "Copy saved"), control::copyNow) }
            if (sync != null) OptionRow(t("Cambiar la contraseña de las copias", "Change the password of the copies")) { isChangingPassword = true }
            OptionRow(t("Dejar de hacer copias", "Stop making copies")) { isStopping = true }
        }
    } else {
        val chosen = place
        if (chosen != null && sync != null) CreatePassword(
            t("Empezar a hacer copias", "Start making copies"), sync,
            t("Esta contraseña abre las copias. Si quieres, puede ser la misma de la sincronización.", "This password opens the copies. If you want, it can be the same one of the synchronisation."),
        ) { password -> control.turnOn(CopyPlan(chosen, rate, kept), password).also { if (it == null) ui.say(t("Copia guardada", "Copy saved")) } }
    }

    fun placed(new: CopyPlace) {
        if (plan == null) place = new else if (new != plan.place) choose(plan.copy(place = new))
    }
    // Here and not in the dialog, which may not be there when the person comes back with the folder.
    val pick = ui.platform.rememberFolderPicker {
        if (it != null) placed(it) else ui.say(t("Urdimbre no puede usar esa carpeta. Elige otra.", "Urdimbre cannot use that folder. Choose another one."))
    }
    if (isPlacing) PlaceDialog(ui, plan?.place ?: place, { isPlacing = false }, pick) { placed(it) }
    if (isRating) ListDialog(t("Cada cuánto", "How often"), { isRating = false }) {
        for (one in CopyRate.entries) OptionRow(nameOf(one)) {
            isRating = false
            if (plan == null) rate = one else choose(plan.copy(rate = one))
        }
    }
    if (isCounting) AskDialog(
        t("Copias que se guardan", "Copies that are kept"), "${plan?.kept ?: kept}", isNumber = true,
        help = t("Entre 1 y 60.", "Between 1 and 60."), accept = { it.toIntOrNull() in PeriodicCopies.KEPT_ALLOWED }, onClose = { isCounting = false },
    ) { if (plan == null) kept = it.toInt() else choose(plan.copy(kept = it.toInt())) }
    if (isStopping) ConfirmDialog(
        t("¿Dejar de hacer copias?", "Stop making copies?"),
        t("Las que ya hay se quedan donde están. Bórralas tú si no las quieres.", "Those already made stay where they are. Delete them yourself if you do not want them."),
        t("Dejar de hacerlas", "Stop making them"), onClose = { isStopping = false },
    ) {
        run(null) {
            control.stop()
            null
        }
    }
}

/** A folder of this device or, for whoever synchronises, of the server. */
@Composable
private fun PlaceDialog(ui: Ui, now: CopyPlace?, onClose: () -> Unit, pick: () -> Unit, onServer: (CopyPlace.Server) -> Unit) {
    var isNaming by remember { mutableStateOf(false) }
    val sync = ui.platform.sync
    val own = Edition.name + t("-copias", "-backups")
    if (isNaming && sync != null) FolderDialog(sync, (now as? CopyPlace.Server)?.folder ?: own, onClose, own, apartFrom = sync.view.folder) {
        onClose()
        onServer(CopyPlace.Server(insideOf(it, own)))
    }
    else ListDialog(t("Dónde", "Where"), onClose) {
        OptionRow(
            here("Una carpeta de este teléfono", "A folder of this phone"),
            if (Language.isOnComputer) t("Mejor en otro disco: si este se estropea, se pierden también.", "Better on another disk: if this one breaks, they are lost too.")
            else t("Si pierdes el teléfono, se pierden también. Puede estar en una tarjeta.", "If you lose the phone, they are lost too. It can be on a card."),
        ) {
            onClose()
            pick()
        }
        if (sync?.view?.place != null) OptionRow(t("Tu servidor", "Your server"), sync.view.place) { isNaming = true }
        else Hint(t("Para dejarlas en Nextcloud o en otro servidor, conéctalo antes en «Sincronización».", "To leave them in Nextcloud or another server, connect it first in “Synchronisation”."))
    }
}

@Composable
private fun FileCopies(ui: Ui, control: SyncControl) {
    var isWriting by remember { mutableStateOf(false) }
    var toRead by remember { mutableStateOf<ByteArray?>(null) }
    val save = ui.platform.rememberFileSaver { saved ->
        ui.say(if (saved) t("Copia guardada", "Copy saved") else t("No se ha podido guardar", "It could not be saved"))
    }
    val pick = ui.platform.rememberFilePicker { toRead = it }

    GroupHeader(t("En un archivo", "In a file"), null)
    Hint(t("Una copia cifrada con todo, cuando quieras y donde quieras.", "An encrypted copy of everything, whenever and wherever you want."))
    OptionRow(t("Guardar una copia cifrada", "Save an encrypted copy")) { isWriting = true }
    OptionRow(t("Recuperar una copia", "Restore a copy"), t("De un archivo o de las periódicas.", "From a file or from the periodic ones."), onClick = pick)

    if (isWriting) {
        AskDialog(t("Contraseña para la copia", "Password for the copy"), help = t("Al menos 12 letras variadas. Sin ella, la copia no se puede abrir.", "At least 12 varied characters. Without it, the copy cannot be opened."), isPassword = true, startsHidden = false, accept = control::isAcceptable, onClose = { isWriting = false }) { password ->
            save("urdimbre-${ui.store.today}.urdimbre") { control.writeCopy(password) }
        }
    }
    toRead?.let { bytes ->
        AskDialog(t("Contraseña de la copia", "Password of the copy"), help = t("Se sumará a lo que hay. No se borra nada.", "It will be added to what there is. Nothing is deleted."), isPassword = true, onClose = { toRead = null }) { password ->
            ui.launch {
                val result = control.readCopy(password, bytes)
                ui.say(result.problem?.let(::explain) ?: t("Recuperados ${result.received} cambios", "${result.received} changes restored"))
            }
        }
    }
}
