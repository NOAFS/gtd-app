// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import gtd.core.Action
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.DaySharing
import gtd.core.DaysChoice
import gtd.core.Gain
import gtd.core.GameHero
import gtd.core.GameState
import gtd.core.GameVillage
import gtd.core.Goal
import gtd.core.Settings
import gtd.core.Tag
import gtd.sync.CopyLock
import gtd.sync.CopyPlace
import gtd.sync.CopyPlan
import gtd.sync.CopyRate
import gtd.sync.CopyServer
import gtd.sync.PeriodicCopies
import gtd.sync.PostQuantum
import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SyncException
import gtd.sync.SyncResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

/** What each person sets, and what the app shares with the phone and with other places. */
@OptIn(ExperimentalTestApi::class)
class SettingsTest : PhoneTest() {
    private class FakeSync(val folderHasData: Boolean) : SyncControl {
        override var view by mutableStateOf(SyncView())
        val used = ArrayList<String>()
        override suspend fun connectNextcloud(address: String, openBrowser: (String) -> Unit) {
            if ("." !in address) throw SyncException(Problem.NotWebDav)
            view = view.copy(connecting = Connecting(isWaiting = true))
        }
        fun acceptInTheBrowser() { view = view.copy(connecting = Connecting(isWaiting = false, folder = "Urdimbre", hasData = folderHasData)) }
        override suspend fun connect(address: String, user: String, password: String, folder: String) = acceptInTheBrowser()
        override suspend fun resume() = Unit
        override fun openBrowserAgain(openBrowser: (String) -> Unit) = Unit
        override fun cancelConnecting() { view = view.copy(connecting = null) }
        override suspend fun folders(path: String) = if (path.isEmpty()) listOfNotNull("Datos", "Fotos", "Urdimbre".takeIf { view.place != null }) else emptyList()
        private fun inside(path: String) = if (path.isEmpty()) "Urdimbre" else "$path/Urdimbre"
        override suspend fun chooseFolder(path: String) { view = view.copy(connecting = view.connecting?.copy(folder = inside(path))) }
        override suspend fun moveTo(path: String): SyncResult {
            view = view.copy(folder = inside(path), oldFolder = view.folder)
            return SyncResult(0, 0)
        }
        override suspend fun deleteOldFolder(): SyncResult {
            view = view.copy(oldFolder = null)
            return SyncResult(0, 0)
        }
        private fun finish(password: String): SyncResult {
            used += password
            if (password == "wrong") return SyncResult(0, 0, Problem.WrongPassword)
            view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = view.connecting?.folder ?: view.folder)
            return SyncResult(0, 0)
        }
        override suspend fun start(password: String) = finish(password)
        override suspend fun sync() = SyncResult(0, 0)
        override suspend fun isPassword(password: String) = password == used.last()
        override suspend fun changePassword(password: String) = finish(password)
        override suspend fun enterNewPassword(password: String) = finish(password)
        /** Why the list of tasks cannot be deleted. */
        var obstacle: Problem? = null
        override suspend fun disconnect(leavingTheTasks: Boolean): Problem? {
            if (!leavingTheTasks) obstacle?.let { return it }
            view = SyncView()
            return null
        }
        override fun suggestPassword() = "uno dos tres cuatro cinco seis"
        override fun isAcceptable(password: String) = password.length >= 12
        override fun writeCopy(password: String) = ByteArray(0)
        override suspend fun readCopy(password: String, bytes: ByteArray) = SyncResult(0, 0)
    }

    private fun withSync(sync: FakeSync, test: ComposeUiTest.() -> Unit) =
        phone(platform = object : Platform.Bare() { override val sync = sync }, test = test)

    @Test fun theEncryptionPasswordIsChangedKnowingThePresentOne() {
        val sync = FakeSync(folderHasData = true)
        sync.used += "la de ahora mismo"
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = "Urdimbre")
        withSync(sync) {
            nav.open(Route.Sync)
            waitForIdle()
            onNodeWithText("Cambiar la contraseña de cifrado").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextInput("otra")
            touch("Seguir")
            onNodeWithText("No es esa.").assertExists()
            onNodeWithText("uno dos tres cuatro cinco seis").assertDoesNotExist()
            shot("sync-present-password")
            onNode(hasSetTextAction()).performTextReplacement("la de ahora mismo")
            touch("Seguir")
            onNodeWithText("uno dos tres cuatro cinco seis").assertExists()
            touch("Cancelar")
        }
    }

    /** Whoever has forgotten it can still set another, but having the device in the hand is not enough. */
    @Test fun whoeverForgetsTheEncryptionPasswordConfirmsWhoTheyAre() {
        var isOwner = false
        val fingerprint = object : PhoneLock {
            override val isAllowed = false
            override fun allow(on: Boolean) = Unit
            override suspend fun ask() = isOwner
        }
        class Lock(override val phone: PhoneLock?, override val isOn: Boolean) : StartLock {
            override suspend fun isRight(password: String) = password == "1234"
            override suspend fun change(password: String?) = true
            override val whatItDoes = ""
            override val ifForgotten = ""
        }
        fun forgetting(phone: PhoneLock?, isOn: Boolean, test: ComposeUiTest.() -> Unit) {
            val sync = FakeSync(folderHasData = true)
            sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = "Urdimbre")
            val lock = Lock(phone, isOn)
            phone(platform = object : Platform.Bare() { override val sync = sync; override val lock = lock }) {
                nav.open(Route.Sync)
                waitForIdle()
                onNodeWithText("Cambiar la contraseña de cifrado").performScrollTo().performClick()
                touch("La he olvidado")
                waitForIdle()
                test()
            }
        }
        val new = "uno dos tres cuatro cinco seis"
        forgetting(fingerprint, isOn = false) { onNodeWithText(new).assertDoesNotExist() }
        isOwner = true
        forgetting(fingerprint, isOn = false) { onNodeWithText(new).assertExists() }
        forgetting(null, isOn = true) {
            onNodeWithText(new).assertDoesNotExist()
            onNode(hasSetTextAction()).performTextInput("1234")
            touch("Seguir")
            onNodeWithText(new).assertExists()
        }
        forgetting(null, isOn = false) {
            onNodeWithText("Falta confirmar que eres tú").assertExists()
            touch("Entendido")
            onNodeWithText(new).assertDoesNotExist()
        }
    }

    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    @Test fun settingsAndLimits() {
        sample()
        phone {
            touchIcon("Más opciones")
            touch("Ajustes")
            shot("settings")
            touch("Planificación")
            onNodeWithText("Cada día por separado").performScrollTo().performClick()
            onNodeWithText("Miércoles").performScrollTo().performClick()
            onNode(hasSetTextAction() and hasText("Minutos")).performTextReplacement("30")
            touch("Aceptar")
            waitForIdle()
        }
        assertEquals(mapOf(3 to 30), db.snapshot.settings.minutesPerDay)
        phone {
            touch("Siguientes")
            hold("Pedir cita en la peluquería")
            touch("Ver detalle")
            waitForIdle()
            touch("Una sola vez")
            onNodeWithText("Con esta, el miércoles suma 1 h. Tu límite es 30 min.").assertExists()
        }
    }

    @Test fun appointmentsOnlyWhenAskedFor() {
        val calendar = object : PhoneCalendar {
            var isAllowed = false
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { onAnswer(isAllowed) }
            override suspend fun calendars() = listOf(CalendarName("1", "Personal", "yo"), CalendarName("2", "Cumpleaños", "yo"))
            override suspend fun appointments(day: LocalDate, without: Set<String>) = listOfNotNull(
                Appointment("Dentista", LocalTime(17, 30), LocalTime(18, 0)),
                Appointment("Desayuno", LocalTime(8, 0), LocalTime(8, 30)),
                Appointment("Cumple de Ana", null, null).takeIf { "2" !in without },
            )
            override fun open(day: LocalDate) = Unit
        }
        sample()
        phone(platform = object : Platform.Bare() { override val calendar = calendar }) {
            onNodeWithText("Dentista", substring = true).assertDoesNotExist()
            runOnIdle { store.showAppointments(true) }
            // What has already ended goes away.
            onNodeWithText("Cumple de Ana · 17:30 Dentista").assertExists()
            touchIcon("Día anterior")
            onNodeWithText("Cumple de Ana · 8:00 Desayuno · 17:30 Dentista").assertExists()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.FEATURES)) }
            onNodeWithText("Calendarios").performScrollTo().performClick()
            shot("calendars")
            touch("Cumpleaños")
            touch("Listo")
            runOnIdle { nav.back() }
            onNodeWithText("8:00 Desayuno · 17:30 Dentista").assertExists()
        }
    }

    @Test fun aNewDeviceBeginsLikeTheOthers() {
        sample()
        db.write { put(db.snapshot.settings.copy(look = "BLACK", accent = "${Accent.BLUE}", appointments = true, hiddenCalendars = setOf("Cumpleaños\nyo"))) }
        val calendar = object : PhoneCalendar {
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { onAnswer(true) }
            override suspend fun calendars() = listOf(CalendarName("8", "Personal", "yo"), CalendarName("9", "Cumpleaños", "yo"))
            override suspend fun appointments(day: LocalDate, without: Set<String>) = emptyList<Appointment>()
            override fun open(day: LocalDate) = Unit
        }
        phone(platform = object : Platform.Bare() { override val calendar = calendar }) {
            assertEquals(Look.SYSTEM, store.look)
            runOnIdle { store.beginLikeOthers() }
            assertEquals(Look.BLACK to Accent.BLUE, store.look to store.accent)
            shot("offer-appointments")
            touch("Sí")
            waitForIdle()
            assertTrue(store.showsAppointments && !store.offersAppointments)
            assertEquals(setOf("9"), store.hiddenCalendars)
            // From then on each one has its own, and says it for the next new one.
            runOnIdle {
                store.changeLook(Look.LIGHT)
                db.write { put(db.snapshot.settings.copy(look = "DARK")) }
                store.beginLikeOthers()
                store.keepOwn()
            }
            assertEquals(Look.LIGHT to "DARK", store.look to store.data.settings.look)
        }
    }

    /** A folder that can be taken away, as a card. */
    private class Card : RemoteFolder {
        val files = sortedMapOf<String, ByteArray>()
        var isIn = true
        override val serverTime = null
        override fun list(path: String): List<RemoteFile> = if (isIn) files.map { RemoteFile(it.key, false, it.value.size.toLong(), null) } else throw SyncException(Problem.AccessDenied)
        override fun get(path: String) = files[path]
        override fun create(path: String, bytes: ByteArray) = files.put(path, bytes) == null
        override fun delete(path: String) { files.remove(path) }
        override fun makeFolder(path: String) { list() }
        override fun deleteIfEmpty() = Unit
    }

    @Test fun copiesGoWhereThePersonSays() {
        sample()
        val card = Card()
        val server = Card()
        var now = 1_773_219_600_000
        var plan: CopyPlan? = null
        val passwords = ArrayList<String>()
        val memory = object : PeriodicCopies.Memory { override var text: String? = null }
        val copies = CopiesControl(
            PeriodicCopies(
                memory, { CopyServer("ana", "Urdimbre") { server } }, { card }, { passwords += it; CopyLock("public", "locked") },
                { ByteArray(9) }, { "abc${now % 997}" }, { now }, { TimeZone.UTC },
            ),
            Dispatchers.Unconfined,
        ) { plan = it }
        val sync = FakeSync(folderHasData = true)
        phone(platform = object : Platform.Bare() {
            override val sync = sync
            override val copies = copies
            @Composable override fun rememberFolderPicker(onPicked: (CopyPlace.Device?) -> Unit): () -> Unit = { onPicked(CopyPlace.Device("card", "Documentos")) }
        }) {
            nav.open(Route.SettingsOf(SettingsPart.DATA))
            waitForIdle()
            onNodeWithText("Periódicas: apagadas").performScrollTo()
            shot("data")
            touch("Copias de seguridad")
            onNodeWithText("Empezar a hacer copias").assertDoesNotExist()
            shot("copies-off")
            touch("Dónde")
            onNodeWithText("conéctalo antes", substring = true).assertExists()
            onNodeWithText("Tu servidor").assertDoesNotExist()
            shot("copies-where")
            touch("Una carpeta de este teléfono")
            onNodeWithText("Este teléfono: Documentos").assertExists()
            touch("Cada cuánto")
            touch("Cada día")
            onNodeWithText("La he apuntado en papel").performScrollTo().performClick()
            shot("copies-password")
            onNodeWithText("Empezar a hacer copias").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("Encendidas").assertExists()
            shot("copies-on")
            runOnIdle {
                assertEquals(CopyPlan(CopyPlace.Device("card", "Documentos"), CopyRate.DAILY), plan)
                assertEquals(listOf("uno dos tres cuatro cinco seis"), passwords)
                assertEquals(1, card.files.size)
                // Once it synchronises, it can go to the server, with the same password.
                sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = "Urdimbre")
            }
            touch("Dónde")
            touch("Tu servidor")
            touch("Urdimbre")
            onNodeWithText("Elegir esta").assertIsNotEnabled()
            onNodeWithText("Aquí están los datos sincronizados", substring = true).assertExists()
            touch("↑ Subir un nivel")
            touch("Datos")
            onNodeWithText("Estará en: Datos / Urdimbre-copias").assertExists()
            shot("copies-server")
            touch("Elegir esta")
            onNodeWithText("Tu servidor: Datos/Urdimbre-copias").assertExists()
            touch("Copias que se guardan")
            onNode(hasSetTextAction()).performTextReplacement("0")
            onNodeWithText("Aceptar").assertIsNotEnabled()
            onNode(hasSetTextAction()).performTextReplacement("7")
            touch("Aceptar")
            runOnIdle {
                assertEquals(CopyPlan(CopyPlace.Server("Datos/Urdimbre-copias"), CopyRate.DAILY, 7), plan)
                assertEquals(1 to 1, card.files.size to server.files.size)
                assertEquals(1, passwords.size)
            }
            touch("Dónde")
            touch("Una carpeta de este teléfono")
            runOnIdle { card.isIn = false }
            onNodeWithText("Hacer una copia ahora").performScrollTo().performClick()
            onNodeWithText("No se puede escribir en la carpeta «Documentos»", substring = true).assertExists()
            shot("copies-failed")
            // Today says it only if it lasts.
            runOnIdle { nav.open(Tab.TODAY) }
            onNodeWithText("Sin copia de seguridad desde", substring = true).assertDoesNotExist()
            runOnIdle {
                now += 5 * 24 * 60 * 60_000L
                copies.update()
            }
            shot("copies-late")
            onNodeWithText("Sin copia de seguridad desde", substring = true).performClick()
            onNodeWithText("Dejar de hacer copias").performScrollTo().performClick()
            touch("Dejar de hacerlas")
            waitForIdle()
            onNodeWithText("Apagadas").assertExists()
            runOnIdle { assertNull(plan) }
        }
    }

    private class FakeDays(view: DaysView) : DaysControl {
        override var view by mutableStateOf(view)
        val used = ArrayList<String?>()
        override fun suggestPassword() = "seis palabras que nadie va a adivinar"
        override fun isAcceptable(password: String) = password.length >= 12
        override suspend fun share(choice: DaysChoice, password: String?): Problem? {
            used += password
            view = view.copy(isOn = true, choice = choice, hasPassword = choice.isEncrypted && (password != null || view.hasPassword))
            return null
        }
        override suspend fun stop(): Problem? = Problem.Offline
    }

    @Test fun daysAreLeftForOtherProgramsOnlyAfterTheWarning() {
        sample()
        val days = FakeDays(DaysView(isPossible = true))
        var copied = ""
        phone(platform = object : Platform.Bare() {
            override val days = days
            override fun copySecret(text: String) { copied = text }
        }) {
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Datos y copias")
            onNodeWithText("Registro para otros programas").performScrollTo().performClick()
            onNodeWithText("no van cifrados", substring = true).assertDoesNotExist()
            onNodeWithText("Apagado").assertExists()
            shot("days")
            touch("Lo que anotas con números")
            // Going back would leave it off, although it seems chosen.
            touchIcon("Volver")
            onNodeWithText("Sigue apagado").assertExists()
            shot("days-leaving")
            touch("Seguir aquí")
            onNodeWithText("Salud").performScrollTo().performClick()
            touch("Carpeta")
            onNode(hasSetTextAction()).performTextReplacement("../x")
            onNodeWithText("Aceptar").assertIsNotEnabled()
            onNode(hasSetTextAction()).performTextReplacement("Datos/días")
            touch("Aceptar")
            onNodeWithText("Días que se guardan").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("91")
            onNodeWithText("Aceptar").assertIsNotEnabled()
            onNode(hasSetTextAction()).performTextReplacement("10")
            touch("Aceptar")
            onNodeWithText("Compartir cifrado").performScrollTo().performClick()
            onNodeWithText("Usar esta").assertIsNotEnabled()
            touch("Sugerir una")
            touch("Copiar")
            shot("days-password")
            touch("Cancelar")
            runOnIdle { assertEquals("seis palabras que nadie va a adivinar" to false, copied to days.view.isOn) }
            onNodeWithText("Cifrar los archivos").performScrollTo().performClick()
            onNodeWithText("no van cifrados", substring = true).assertExists()
            shot("days-plain")
            onNodeWithText("Compartir sin cifrar").performScrollTo().performClick()
            val choice = DaysChoice(DaySharing(setOf("salud"), withMeasures = true), "Datos/días", 10, isEncrypted = false)
            runOnIdle { assertEquals(DaysView(true, true, choice), days.view) }
            onNodeWithText("Cifrar los archivos").performScrollTo().performClick()
            onNodeWithText("Guardar los cambios").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("una que es mía")
            touch("Usar esta")
            runOnIdle { assertEquals(DaysView(true, true, choice.copy(isEncrypted = true), hasPassword = true) to "una que es mía", days.view to days.used.last()) }
            onNodeWithText("Guardar los cambios").assertDoesNotExist()
            onNodeWithText("Cambiar la contraseña").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("otra distinta mía")
            touch("Usar esta")
            runOnIdle { assertEquals("otra distinta mía", days.used.last()) }
            runOnIdle { days.view = days.view.copy(written = 1_773_219_600_000) }
            onNodeWithText("Encendido").performScrollTo()
            onNodeWithText("Último archivo escrito", substring = true).assertExists()
            shot("days-on")
            onNodeWithText("Las notas al marcar algo").performScrollTo().performClick()
            touchIcon("Volver")
            touch("Salir sin guardar")
            onNodeWithText("Encendido").assertExists()
            onNodeWithText("Registro para otros programas").performScrollTo().performClick()
            runOnIdle { nav.back() }
            onNodeWithText("Encendido").performScrollTo()
            onNodeWithText("Registro para otros programas").performScrollTo().performClick()
            onNodeWithText("Dejar de compartir y borrar los archivos").performScrollTo().performClick()
            onNodeWithText("No hay conexión con tu servidor. Se volverá a intentar.").assertExists()
        }
    }

    @Test fun theFolderOfTheDaysIsChosenAmongThoseOfTheServer() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView(place = "ana", folder = "Datos")
        val days = FakeDays(DaysView(isPossible = true, isOn = true, choice = DaysChoice(folder = "Urdimbre-días", isEncrypted = false)))
        phone(platform = object : Platform.Bare() {
            override val sync = sync
            override val days = days
        }) {
            runOnIdle { nav.open(Route.Days) }
            touch("Carpeta")
            onNodeWithText("Estará en: Urdimbre-días").assertExists()
            touch("Datos")
            onNodeWithText("Aquí están los datos sincronizados", substring = true).assertExists()
            onNodeWithText("Elegir esta").assertIsNotEnabled()
            touch("↑ Subir un nivel")
            touch("Fotos")
            onNodeWithText("Estará en: Fotos / Urdimbre-días").assertExists()
            shot("days-folder")
            touch("Elegir esta")
            onNodeWithText("Los archivos irán ahí", substring = true).assertExists()
            shot("days-moving")
            onNodeWithText("Guardar los cambios").performScrollTo().performClick()
            runOnIdle { assertEquals("Fotos/Urdimbre-días", days.view.choice?.folder) }
            onNodeWithText("Los archivos irán ahí", substring = true).assertDoesNotExist()
            onNodeWithText("Carpeta").performScrollTo().performClick()
            touch("Escribir la ruta")
            onNode(hasSetTextAction()).performTextReplacement("Fotos/Resumen/días")
            touch("Aceptar")
            onNodeWithText("Guardar los cambios").performScrollTo().performClick()
            runOnIdle { assertEquals("Fotos/Resumen/días", days.view.choice?.folder) }
            // The password of the data is not for another program to keep.
            runOnIdle { sync.used += "la de mis datos cifrados" }
            onNodeWithText("Cifrar los archivos").performScrollTo().performClick()
            onNodeWithText("Guardar los cambios").performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("la de mis datos cifrados")
            touch("Usar esta")
            onNodeWithText("Es la de tus datos cifrados", substring = true).assertExists()
            shot("days-password-refused")
            runOnIdle { assertEquals(false, days.view.choice?.isEncrypted) }
        }
    }

    /** As the lock does when the app comes back: one leaves to put the password in the other program. */
    @Test fun whatIsChosenForTheDaysSurvivesTheLock() {
        val days = FakeDays(DaysView(isPossible = true))
        var isClosed by mutableStateOf(false)
        val platform = object : Platform.Bare() { override val days = days }
        runSkikoComposeUiTest(size = Size(822f, 1782f), density = Density(2f)) {
            store = AppStore(db) { time }
            nav = Navigator()
            setContent {
                val saved = rememberSaveableStateHolder()
                if (!isClosed) saved.SaveableStateProvider("app") { AppTheme(Look.LIGHT, store.accent) { App(store, nav, platform) } }
            }
            runOnIdle { nav.open(Route.Days) }
            touch("Lo que anotas con números")
            onNodeWithText("Las notas al marcar algo").performScrollTo().performClick()
            onNodeWithText("Compartir cifrado").performScrollTo().performClick()
            runOnIdle { isClosed = true }
            waitForIdle()
            runOnIdle { isClosed = false }
            touch("Sugerir una")
            touch("Usar esta")
            runOnIdle { assertEquals(DaysChoice(DaySharing(withMeasures = true, withNotes = true), "Urdimbre-días"), days.view.choice) }
        }
    }

    @Test fun aGameIsConnectedByComparingItsCode() {
        sample()
        db.write { put(Tag("t-lectura", "lectura")); put(Tag("t-calma", "calma")) }
        val game = object : GameControl {
            override var view by mutableStateOf(GameView())
            override fun start() { view = GameView(GameStep.WAITING) }
            override fun cancel() { view = GameView() }
            override fun accept(code: String): Boolean {
                if (code != view.code) return false
                view = view.copy(step = GameStep.CONNECTED, code = null)
                return true
            }
            override fun disconnect() { view = GameView() }
            override fun shareTag(id: String, isShared: Boolean) { view = view.copy(tags = if (isShared) view.tags + id else view.tags - id) }
            override suspend fun refresh() {
                view = view.copy(state = GameState(GameHero("Ana", 3, 0.5), GameVillage(buildings = 1)))
            }
        }
        phone(platform = object : Platform.Bare() { override val game = game }) {
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Funciones")
            onNodeWithText("Conexión con un juego").performScrollTo().performClick()
            onNodeWithText("Apagada").assertExists()
            onNodeWithText("Esencial: ", substring = true).assertExists()
            shot("game")
            onNodeWithText("Conectar un juego").performScrollTo().performClick()
            shot("game-waiting")
            runOnIdle { game.view = GameView(GameStep.COMPARING, "El Poblado", "org.example.village", "012345") }
            onNodeWithText("012 345").assertExists()
            onNodeWithText("org.example.village").assertExists()
            shot("game-code")
            touch("Es el mismo, conectar")
            onNodeWithText("Héroe: Ana · nivel 3 · 50 % hasta el siguiente").assertExists()
            onNodeWithText("Poblado: 1 edificio").assertExists()
            shot("game-on")
            // No tag is shared until it is chosen.
            onNodeWithText("#lectura", substring = true).assertDoesNotExist()
            onNodeWithText("lectura").performScrollTo().performClick()
            runOnIdle { assertEquals(setOf("t-lectura"), game.view.tags) }
            onNodeWithText("#lectura: 0 de 0", substring = true).assertExists()
            onNodeWithText("#calma", substring = true).assertDoesNotExist()
            shot("game-tags")
            onNodeWithText("lectura").performScrollTo().performClick()
            runOnIdle { assertEquals(emptySet(), game.view.tags) }
            runOnIdle { game.view = game.view.copy(problem = GameProblem.NOT_INSTALLED) }
            onNodeWithText("El juego no está instalado", substring = true).assertExists()
            onNodeWithText("Desconectar").performScrollTo().performClick()
            onNodeWithText("¿Desconectar el juego?").assertExists()
            onAllNodesWithText("Desconectar").onLast().performClick()
            runOnIdle { assertEquals(GameStep.OFF, game.view.step) }
        }
    }

    @Test fun tasksAreSharedOnlyAfterTheWarning() {
        sample()
        val tasks = object : TasksControl {
            override var view by mutableStateOf(TasksView(isPossible = true))
            override suspend fun share(choice: TasksChoice): Problem? {
                view = view.copy(isOn = true, choice = choice)
                return null
            }
            override suspend fun stop(): Problem? = Problem.Offline
        }
        phone(platform = object : Platform.Bare() { override val tasks = tasks }) {
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Datos y copias")
            onNodeWithText("Tareas en Nextcloud").performScrollTo().performClick()
            onNodeWithText("no va cifrada", substring = true).assertExists()
            onNodeWithText("también las notas", substring = true).assertExists()
            onNodeWithText("Las notas").performScrollTo().performClick()
            onNodeWithText("también las notas", substring = true).assertDoesNotExist()
            onNodeWithText("Salud").performScrollTo().performClick()
            touchIcon("Volver")
            touch("Seguir aquí")
            onNodeWithText("Apagado").performScrollTo()
            shot("tasks")
            onNodeWithText("Compartir sin cifrar").performScrollTo().performClick()
            runOnIdle { assertEquals(TasksView(true, true, TasksChoice(setOf("salud"), withNotes = false)), tasks.view) }
            onNodeWithText("Guardar los cambios").assertDoesNotExist()
            onNodeWithText("Dejar de compartir y borrar la lista").performScrollTo().performClick()
            onNodeWithText("No hay conexión con tu servidor. Se volverá a intentar.").assertExists()
        }
    }

    @Test fun hidingInTheRecentAppsIsOffAtFirst() {
        phone(platform = object : Platform.Bare() { override val canHideInRecents = true }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            runOnIdle { assertEquals(false, store.hidesInRecents) }
            onNodeWithText("Ocultar en las apps recientes").performScrollTo().performClick()
            shot("hide-in-recents")
            runOnIdle { assertEquals(true to true, store.hidesInRecents to AppStore(db) { time }.hidesInRecents) }
            onNodeWithText("Ocultar en las apps recientes").performClick()
            runOnIdle { assertEquals(false to false, store.hidesInRecents to AppStore(db) { time }.hidesInRecents) }
        }
    }

    private class FakeReminders(val isAllowed: Boolean = true) : Reminders {
        var asked = 0
        @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { asked++; onAnswer(isAllowed) }
        override val areOnTime = true
        override fun askToBeOnTime() = Unit
    }

    private fun phoneWith(reminders: Reminders) = object : Platform.Bare() { override val reminders = reminders }

    @Test fun anActionCanHaveSeveralReminders() {
        sample()
        phone(platform = phoneWith(FakeReminders())) {
            onNodeWithText("Meditar").performTouchInput { longClick() }
            touch("Ver detalle")
            onNodeWithText("Añadir otro aviso").assertDoesNotExist()
            onNodeWithText("Hora").performClick()
            touch("Aceptar")
            repeat(2) {
                onNodeWithText("Añadir otro aviso").performScrollTo().performClick()
                if (it == 1) shot("another-reminder")
                touch("Aceptar")
            }
            fun times() = store.data.actions.getValue("Meditar").run { listOfNotNull(time) + otherTimes }.map { it.hour }
            runOnIdle { assertEquals(listOf(9, 10, 11), times()) }
            shot("several-reminders")
            touch("10:00")
            touch("Quitar")
            runOnIdle { assertEquals(listOf(9, 11), times()) }
            touch("9:00")
            touch("Quitar")
            runOnIdle { assertEquals(listOf(11), times()) }
            runOnIdle { store.remindHere(false) }
            touch("Encender los avisos")
            runOnIdle { assertEquals(true, store.remindsHere) }
            onNodeWithText("Encender los avisos").assertDoesNotExist()
        }
    }

    @Test fun offersRemindersAsSoonAsSomethingHasATime() {
        sample()
        val reminders = FakeReminders()
        phone(platform = phoneWith(reminders)) {
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
            // Nothing will come of what is avoided or is late.
            runOnIdle {
                store.save(store.data.actions.getValue("Bebidas azucaradas").copy(time = LocalTime(9, 0)))
                store.save(Action("late", "Tarde", start, due = LocalDate(2026, 3, 8), time = LocalTime(9, 0)))
            }
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
            // From another device or from Todoist.
            runOnIdle { store.save(store.data.actions.getValue("Meditar").copy(time = LocalTime(9, 0))) }
            onNodeWithText("¿Quieres que te avise?").assertExists()
            shot("offer-reminders")
            runOnIdle { assertEquals(0 to null, reminders.asked to store.remindsHere) }
            touch("Sí, avísame")
            runOnIdle { assertEquals(1 to true, reminders.asked to store.remindsHere) }
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
        }
    }

    @Test fun oneQuestionAtATimeWhenOpening() {
        sample()
        db.write {
            put(Settings(asksUnmarked = true, askedUntil = LocalDate(2026, 3, 9), attributes = true))
            put(Attribute("f", "Fuerza"))
            put(store0().actions.getValue("Meditar").copy(time = LocalTime(9, 0), gains = mapOf(start to Gain(mapOf("f" to 2)))))
        }
        phone(platform = phoneWith(FakeReminders())) {
            onNodeWithText("¿Hiciste algo de esto?").assertExists()
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
            touch("Meditar")
            onNodeWithText("+2 Fuerza").assertExists()
            touch("Listo")
            onNodeWithText("¿Quieres que te avise?").assertExists()
        }
    }

    @Test fun whoSaysNoToRemindersIsNotAskedAgain() {
        sample()
        db.write { put(Action("call", "Llamar", start, due = LocalDate(2026, 3, 20), time = LocalTime(9, 0))) }
        val reminders = FakeReminders()
        phone(platform = phoneWith(reminders)) {
            touch("No")
            runOnIdle { assertEquals(0 to false, reminders.asked to AppStore(db) { time }.remindsHere) }
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
        }
    }

    @Test fun whatIsCapturedCanHaveATime() {
        sample()
        phone(platform = phoneWith(FakeReminders())) {
            touchIcon("Capturar")
            onNode(hasSetTextAction()).performTextInput("Llamar al banco")
            onNodeWithText("Hora").performClick()
            touch("Aceptar")
            shot("capture-time")
            // It waits until one has finished writing.
            onNodeWithText("¿Quieres que te avise?").assertDoesNotExist()
            touch("Guardar")
            val made = runOnIdle { store.data.actions.values.single { it.name == "Llamar al banco" } }
            assertEquals(LocalTime(9, 0), made.time)
            // It is nine already.
            assertEquals(LocalDate(2026, 3, 12), made.due)
            onNodeWithText("¿Quieres que te avise?").assertExists()
        }
    }

    @Test fun aTimeAsksForPermissionOnlyOnce() {
        sample()
        var asked = 0
        val reminders = object : Reminders {
            @Composable override fun rememberPermission(onAnswer: (Boolean) -> Unit) = { asked++; onAnswer(true) }
            override val areOnTime = false
            override fun askToBeOnTime() = Unit
        }
        phone(platform = object : Platform.Bare() { override val reminders = reminders }) {
            runOnIdle { assertEquals(null, store.remindsHere) }
            repeat(2) {
                onNodeWithText("Meditar").performTouchInput { longClick() }
                touch("Ver detalle")
                onNodeWithText("Hora").performClick()
                shot("time")
                touch("Aceptar")
                touchIcon("Volver")
                onNodeWithText("9:00", substring = true).assertExists()
            }
            runOnIdle { assertEquals(1 to true, asked to store.remindsHere) }
            touchIcon("Más opciones")
            touch("Ajustes")
            touch("Funciones")
            onNodeWithText("Permitir la hora exacta").performScrollTo().assertExists()
            shot("reminders")
            onNodeWithText("Avisos en este teléfono").performScrollTo().performClick()
            runOnIdle { assertEquals(false, store.remindsHere) }
        }
    }

    @Test fun onAComputerTheTextsDoNotSpeakOfAPhone() {
        assertEquals("Unir este teléfono", here("Unir este teléfono", "Join this phone"))
        Language.isOnComputer = true
        try {
            val sync = FakeSync(folderHasData = true)
            withSync(sync) {
                touch("Ya tengo datos de Urdimbre")
                field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
                touch("Conectar")
                runOnIdle { sync.acceptInTheBrowser() }
                onNodeWithText("Unir este ordenador").assertExists()
            }
            val all = listOf(Problem.AccessDenied, Problem.ConnectionLost, Problem.BadCertificate, Problem.PasswordChanged, Problem.UpdateNeeded, Problem.MissingChanges, Problem.Moved, Problem.NotPostQuantum, Problem.PhoneFailed("x"))
            for (isSpanish in listOf(true, false)) {
                Language.isSpanish = isSpanish
                for (problem in all) explain(problem).let { assertFalse("fono" in it || "phone" in it, it) }
            }
        } finally {
            Language.isOnComputer = false
            Language.isSpanish = true
        }
    }

    @Test fun theIconOfTheAppCanBeChosen() {
        val control = object : IconControl {
            override var chosen by mutableStateOf(AppIcon.CONSTELLATION)
            override fun choose(new: AppIcon) { chosen = new }
            @Composable override fun Picture(icon: AppIcon, modifier: Modifier) = Box(modifier.background(Color(0xFF3A3355)))
        }
        phone(platform = object : Platform.Bare() { override val icon = control }) {
            touch("Empezar")
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Constelación").performScrollTo().assertIsSelected()
            touch("Vidriera")
            touch("Cancelar")
            assertEquals(AppIcon.CONSTELLATION, control.chosen)
            touch("Vidriera")
            touch("Cambiar")
            assertEquals(AppIcon.GLASS, control.chosen)
            onNodeWithText("Vidriera").assertIsSelected()
            onNodeWithText("Constelación").assertIsNotSelected()
            shot("icon")
        }
    }

    @Test fun theLanguageCanBeChosenBeforeStarting() {
        val control = object : LanguageControl {
            override var chosen by mutableStateOf(LanguageChoice.SYSTEM)
            override fun choose(new: LanguageChoice) {
                chosen = new
                Language.isSpanish = new == LanguageChoice.SPANISH
            }
        }
        try {
            phone(platform = object : Platform.Bare() {
                override val language = control
                override val sync = FakeSync(folderHasData = true)
            }) {
                shot("start-language")
                touch("Hogar")
                touch("Ocio")
                touch("English")
                onNodeWithText("Which parts of your life do you want to look after?").assertExists()
                shot("start-language-english")
                touch("Start")
                // What had been chosen is still chosen, now with its name in the other language.
                runOnIdle { assertEquals(listOf("Health", "Work", "Family and friends", "Leisure"), store.data.areas.values.sortedBy { it.order }.map { it.name }) }
            }
        } finally {
            Language.isSpanish = true
        }
    }

    @Test fun startSynchronising() {
        val sync = FakeSync(folderHasData = false)
        withSync(sync) {
            touch("Ya tengo datos de Urdimbre")
            field("Dirección de tu Nextcloud").performTextInput("nube")
            shot("sync-connect")
            touch("Conectar")
            onNodeWithText("En esa dirección no hay un Nextcloud ni una carpeta WebDAV.").assertExists()
            field("Dirección de tu Nextcloud").performTextReplacement("nube.example.org")
            touch("Conectar")
            onNodeWithText("Paso 1 de 2", substring = true).assertExists()
            shot("sync-browser")
            runOnIdle { sync.acceptInTheBrowser() }
            onNodeWithText("Empezar a sincronizar").assertIsNotEnabled()
            touch("Carpeta")
            touch("Datos")
            onNodeWithText("Estará en: Datos / Urdimbre").assertExists()
            shot("sync-folder")
            touch("Elegir esta")
            onNodeWithText("Datos / Urdimbre").assertExists()
            touch("La he apuntado en papel")
            shot("sync-password")
            touch("Empezar a sincronizar")
            onNodeWithText("Con ana en nube.example.org").assertExists()
            assertEquals(listOf("uno dos tres cuatro cinco seis"), sync.used)
            shot("sync-connected")
            runOnIdle { sync.view = sync.view.copy(problem = Problem.PasswordChanged) }
            touch("Escribir la contraseña")
            onNode(hasSetTextAction()).performTextInput("otra")
            onNodeWithText("Ver").assertExists()
            touch("Aceptar")
            waitForIdle()
            assertEquals("otra", sync.used.last())
            touchIcon("Volver")
        }
    }

    @Test fun postQuantumEncryption() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, isConnectionPostQuantum = false)
        withSync(sync) {
            touch("Ya tengo datos de Urdimbre")
            onNodeWithText("Tu servidor no admite la protegida", substring = true).performScrollTo()
            shot("sync-post-quantum")
            touch("Exigir conexión poscuántica")
            runOnIdle {
                assertTrue(PostQuantum.isRequired)
                assertTrue(PhoneSettings(store.db).requiresPostQuantum)
                sync.view = sync.view.copy(problem = Problem.NotPostQuantum)
            }
            onNodeWithText("no admite conexiones poscuánticas", substring = true).assertExists()
            touch("Exigir conexión poscuántica")
            runOnIdle { assertFalse(PostQuantum.isRequired) }
        }
    }

    @Test fun aLostConnectionIsNotSilent() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView(problem = Problem.ConnectionLost)
        sample()
        phone(platform = object : Platform.Bare() { override val sync = sync }) {
            onNodeWithText("ha perdido la conexión", substring = true).performClick()
            shot("sync-lost")
            field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
            touch("Conectar")
            runOnIdle { sync.acceptInTheBrowser() }
            field("Contraseña de cifrado").performTextInput("right")
            touch("Unir este teléfono")
            onNodeWithText("Sincronizar ahora").assertExists()
            onNodeWithText("ha perdido la conexión", substring = true).assertDoesNotExist()
        }
    }

    @Test fun leavingIsPossibleWithoutTheServer() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0)
        sync.obstacle = Problem.Offline
        withSync(sync) {
            touch("Ya tengo datos de Urdimbre")
            touch("Dejar de sincronizar")
            onAllNodesWithText("Dejar de sincronizar").onLast().performClick()
            onNodeWithText("seguirán en tu servidor sin cifrar", substring = true).assertExists()
            runOnIdle { assertNotNull(sync.view.place) }
            touch("Dejar de sincronizar igualmente")
            runOnIdle { assertNull(sync.view.place) }
        }
    }

    @Test fun joinFromASecondPhone() {
        val sync = FakeSync(folderHasData = true)
        withSync(sync) {
            touch("Ya tengo datos de Urdimbre")
            field("Dirección de tu Nextcloud").performTextInput("nube.example.org")
            touch("Conectar")
            runOnIdle { sync.acceptInTheBrowser() }
            field("Contraseña de cifrado").performTextInput("wrong")
            touch("Unir este teléfono")
            onNodeWithText("Esa contraseña no abre los datos.").assertExists()
            field("Contraseña de cifrado").performTextReplacement("right")
            touch("Unir este teléfono")
            onNodeWithText("Sincronizar ahora").assertExists()
        }
    }

    @Test fun theDataGoToAnotherFolder() {
        val sync = FakeSync(folderHasData = true)
        sync.view = SyncView("ana en nube.example.org", lastSuccess = 0, folder = "Urdimbre")
        withSync(sync) {
            touch("Ya tengo datos de Urdimbre")
            touch("Carpeta")
            touch("Datos")
            touch("Elegir esta")
            onNodeWithText("Irán a Datos / Urdimbre", substring = true).assertExists()
            shot("sync-move")
            touch("Llevarlos")
            onNodeWithText("Tus datos están en la nueva carpeta").assertExists()
            onNodeWithText("La carpeta anterior, Urdimbre,", substring = true).assertExists()
            shot("sync-moved")
            touch("Borrarla ya")
            touch("Borrar")
            onNodeWithText("La carpeta anterior", substring = true).assertDoesNotExist()
            assertEquals("Datos/Urdimbre", sync.view.folder)
        }
    }

    @Test fun whatWasLeftHalfwayGoesOn() {
        val sync = FakeSync(folderHasData = false)
        sync.acceptInTheBrowser()
        sample()
        phone(platform = object : Platform.Bare() { override val sync = sync }) {
            touch("Falta un paso para empezar a sincronizar")
            onNodeWithText("Paso 2 de 2", substring = true).assertExists()
            touch("Cancelar")
            field("Dirección de tu Nextcloud").assertExists()
        }
    }

    @Test fun theColourOfTheAppCanBeChosen() {
        sample()
        phone(dark = true) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Rosa").performScrollTo().performClick()
            runOnIdle { assertEquals("328", db.local("accent")) }
            onNodeWithContentDescription("Tono del color de la app").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(214f) }
            runOnIdle { assertEquals(Accent.BLUE to "214", store.accent to db.local("accent")) }
            onNodeWithText("Azul").performScrollTo().assertIsSelected()
            shot("accent-dark")
            runOnIdle { store.changeAccent(Accent.PURPLE) }
            runOnIdle { nav.open(Route.EditRoutine("Meditar")) }
            onNodeWithText("Meditar").assertExists()
            shot("accent-routine")
            onNodeWithText("Variantes").performScrollTo()
            onNodeWithText("Meditar").assertIsDisplayed()
        }
    }

    @Test fun aWidgetCanBeReadOverAnyWallpaper() {
        val pictures = listOf(Color.Black, Color.White, Color.Gray, Color(0xFF2060C0), Color(0xFFE0A030), Color(0xFF708090))
        val shades = listOf(0xFF205080, 0xFFB0D0F0, 0xFFF0F4FA, 0xFF101C28).map { Color(it) }
        for (picture in pictures) for (isDark in listOf(true, false)) for (background in WidgetBackground.entries) for (accent in WidgetAccent.entries) for (text in WidgetText.entries) {
            for (opacity in 0..100 step 10) for (isLight in listOf(null, true, false)) {
                val phone = PhoneColors(picture, isLight, shades[0], shades[1], shades[2], shades[3])
                val colors = WidgetLook(opacity = opacity, background = background, accent = accent, text = text).colors(isDark, phone)
                val case = "$picture $isDark $background $accent $text $opacity $isLight"
                // Any part of the picture can be behind, whatever its main colour.
                if (opacity < 60) assertNotNull(colors.halo, case)
                val behind = colors.halo ?: colors.background.compositeOver(picture)
                val least = if (text == WidgetText.AUTO || colors.halo != null) 4.5f else 3f
                assertTrue(contrast(colors.ink, behind) >= least, case)
                assertTrue(contrast(colors.quiet, behind) >= least, case)
                assertTrue(contrast(colors.accent, behind) >= 3f, case)
            }
        }
        // Without knowing anything of the wallpaper there are colours all the same.
        WidgetLook(background = WidgetBackground.WALLPAPER, accent = WidgetAccent.WALLPAPER, text = WidgetText.WALLPAPER).colors(true, PhoneColors())
        // A picture with a bit of everything has white letters, and one that is all light has them black.
        fun ink(isLight: Boolean) = WidgetLook(opacity = 0).colors(false, PhoneColors(Color.Gray, isLight)).ink
        assertEquals(Color.White to Color.Black, ink(false) to ink(true))
    }

    @Test fun theShadowOfAWidgetIsTheOneChosen() {
        val pictures = listOf(Color.Black, Color.White, Color.Gray, Color(0xFF2060C0), Color(0xFFE0A030))
        for (picture in pictures) for (isDark in listOf(true, false)) for (opacity in 0..100 step 20) for (isLight in listOf(null, true, false)) {
            fun look(shadow: WidgetShadow, color: WidgetShadowColor = WidgetShadowColor.AUTO, text: WidgetText = WidgetText.AUTO) =
                WidgetLook(opacity = opacity, shadow = shadow, shadowColor = color, text = text).colors(isDark, PhoneColors(picture, isLight))
            val case = "$picture $isDark $opacity $isLight"
            val none = look(WidgetShadow.NONE)
            assertNull(none.halo, case)
            // Without a shadow, the letters stay as they were, and the details are at least seen over the main colour.
            val usual = look(WidgetShadow.AUTO)
            assertEquals(listOf(usual.ink, usual.quiet, usual.line), listOf(none.ink, none.quiet, none.line), case)
            assertTrue(none.accent == none.ink || contrast(none.accent, none.background.compositeOver(picture)) >= 3f, case)
            for (color in WidgetShadowColor.entries) for (text in WidgetText.entries) {
                val colors = look(WidgetShadow.SOFT, color, text)
                assertEquals(WidgetShadow.SOFT, colors.shadow, case)
                if (color != WidgetShadowColor.AUTO) assertTrue(colors.halo in listOf(color.light, color.dark), case)
                // The letters that the app chooses can always be read over the shadow that the person did.
                if (opacity < 60 && text == WidgetText.AUTO) assertTrue(contrast(colors.ink, colors.halo!!) >= 4.5f, "$case $color")
            }
        }
    }

    @Test fun eachWidgetHasItsOwnLook() {
        sample()
        val control = object : WidgetControl {
            override var looks by mutableStateOf(mapOf(7 to WidgetLook(), 9 to WidgetLook()))
            override fun change(id: Int, look: WidgetLook) { looks = looks + (id to look) }
            override val phoneColors = PhoneColors(Color(0xFF2A4B7C))
        }
        phone(platform = object : Platform.Bare() { override val widgets = control }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Aspecto del widget 2").performScrollTo().performClick()
            touch("Filas más juntas")
            touch("No mostrar")
            onNodeWithText("En la app siguen.", substring = true).assertExists()
            touch("Al lado, sin la duración")
            onNodeWithText("Oscuro").performScrollTo().performClick()
            onAllNodesWithText("Blanco")[0].performScrollTo().performClick()
            onAllNodesWithText("Naranja").onLast().performScrollTo().performClick()
            touch("Sin sombra")
            onNodeWithText("Color de la sombra").assertDoesNotExist()
            touch("Fuerte")
            onAllNodesWithText("Azul")[1].performScrollTo().performClick()
            onNode(hasContentDescription("Opacidad del fondo")).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
            waitForIdle()
            shot("widget-look")
            assertEquals(WidgetLook(), control.looks[7])
            assertEquals(WidgetLook(opacity = 40, background = WidgetBackground.DARK, accent = WidgetAccent.ORANGE, text = WidgetText.WHITE, shadow = WidgetShadow.STRONG, shadowColor = WidgetShadowColor.BLUE, isTight = true, note = WidgetNote.BESIDE_WITHOUT_DURATION), control.looks[9])
            assertEquals(listOf("ESSENTIAL", "IMPORTANT", "IMPROVEMENT", "WIDE"), store.widgetGroups().map { it.name })
        }
    }

    @Test fun eachLookShowsWhatBelongsTogether() {
        sample()
        db.write {
            put(Area("mente", "Mente", parent = "salud", order = 1.0))
            put(Goal("g", "Dormir mejor", start, "salud"))
        }
        for (look in listOf(Look.LIGHT, Look.DARK, Look.BLACK, Look.INK)) {
            for ((name, route) in listOf("today" to null, "place" to Route.ShowPlace("salud"), "settings" to Route.Settings, "features" to Route.SettingsOf(SettingsPart.FEATURES), "areas" to Route.Areas)) {
                phone(look = look) {
                    runOnIdle { route?.let(nav::open) }
                    waitForIdle()
                    shot("blocks-$name-$look")
                }
            }
        }
    }

    @Test fun theClosingsCanBeCopied() {
        sample()
        var copied = ""
        phone(platform = object : Platform.Bare() {
            override val keepsClosings = true
            override suspend fun closings() = listOf(Closing(0, "La app falló", "java.lang.IllegalStateException"))
            override fun copy(text: String) { copied = text }
        }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.ABOUT)) }
            onNodeWithText("Cierres inesperados").performScrollTo().performClick()
            onNodeWithText("La app falló").assertExists()
            shot("closings")
            touch("Copiar todo")
            runOnIdle { assertTrue("IllegalStateException" in copied) }
        }
    }

    @Test fun onlyWarnsWhenThePersonCanHelp() {
        val day = 86_400_000L
        fun warning(problem: Problem?, days: Int) = syncWarning(SyncView("x", lastSuccess = 0, problem = problem), days * day)
        assertNull(warning(null, 30))
        assertNull(warning(Problem.Offline, 1))
        assertNotNull(warning(Problem.Offline, 2))
        assertNotNull(warning(Problem.AccessDenied, 0))
        assertNotNull(syncWarning(SyncView(problem = Problem.ConnectionLost), 0))
    }

    @Test fun settingsChangeWhatIsOffered() {
        sample()
        db.write { put(Goal("g", "Tocar la guitarra", start, "salud")) }
        phone {
            openAreas()
            onNodeWithText("Tocar la guitarra").assertExists()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.FEATURES)) }
            onNodeWithText("Objetivos").performScrollTo().performClick()
            onNodeWithText("Tarea del día").performScrollTo().performClick()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
            onNodeWithText("Tinta electrónica").performScrollTo().performClick()
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.PLANNING)) }
            onAllNodesWithText("Esencial").onFirst().performScrollTo().performClick()
            onNode(hasSetTextAction()).performTextReplacement("Sin falta")
            touch("Aceptar")
            waitForIdle()
            shot("settings-names")
            runOnIdle { nav.open(Route.Areas) }
            onNodeWithText("Tocar la guitarra").assertDoesNotExist()
            runOnIdle { nav.open(Tab.TODAY) }
            onNodeWithText("Sin falta").assertExists()
            onNodeWithText("Elegir la tarea del día").assertDoesNotExist()
            assertEquals(Look.INK, store.look)
        }
        assertEquals(1, db.snapshot.goals.size)
    }

    @Test fun theSizeChangesEverythingAlsoTheDialogs() {
        sample()
        val control = object : ZoomControl {
            override var percent by mutableStateOf(ZoomControl.USUAL)
            override fun choose(new: Int) { percent = new }
        }
        val platform = object : Platform.Bare() { override val zoom = control }
        runSkikoComposeUiTest(size = Size(822f, 1782f), density = Density(2f)) {
            store = AppStore(db) { time }
            nav = Navigator()
            setContent { Zoomed(control.percent) { AppTheme(Look.LIGHT, store.accent) { App(store, nav, platform) } } }
            fun heightOf(text: String) = onNodeWithText(text).fetchSemanticsNode().size.height
            fun dialog(): Int {
                runOnIdle { nav.open(Route.SettingsOf(SettingsPart.PLANNING)) }
                onAllNodesWithText("Esencial").onFirst().performScrollTo().performClick()
                waitForIdle()
                shot("zoom-dialog-${control.percent}")
                return heightOf("Aceptar").also { touch("Cancelar") }
            }
            val usual = dialog()
            for ((percent, name) in listOf(150 to "150 %", 70 to "70 %")) {
                runOnIdle { nav.open(Route.SettingsOf(SettingsPart.LOOK)) }
                onNodeWithText(name).performScrollTo().performClick()
                waitForIdle()
                assertEquals(percent, control.percent)
                shot("zoom-look-$percent")
                assertEquals(usual * percent / 100f, dialog().toFloat(), 3f)
                for (tab in Tab.entries) {
                    runOnIdle { nav.open(tab) }
                    shot("zoom-${tab.name.lowercase()}-$percent")
                }
                touchIcon("Más opciones")
                shot("zoom-menu-$percent")
                runOnIdle { nav.open(Tab.TODAY) }
                waitForIdle()
            }
        }
    }

    @Test fun theLanguageCanBeChosenAndFoundFromTheWrongOne() {
        val control = object : LanguageControl {
            override var chosen by mutableStateOf(LanguageChoice.SYSTEM)
            override fun choose(new: LanguageChoice) {
                chosen = new
                Language.isSpanish = new == LanguageChoice.SPANISH
            }
        }
        Language.isSpanish = false
        phone(platform = object : Platform.Bare() { override val language = control }) {
            runOnIdle { nav.open(Route.Settings) }
            touch("Look and language (Idioma)")
            onNodeWithText("Language (Idioma)").performScrollTo()
            onNodeWithText("Español").performScrollTo().performClick()
            onNodeWithText("Aspecto e idioma (Language)").assertExists()
            shot("settings-language")
            onNodeWithText("English").performScrollTo().performClick()
            onNodeWithText("Look and language (Idioma)").assertExists()
            assertEquals(LanguageChoice.ENGLISH, control.chosen)
        }
    }

    @Test fun oneLimitForEveryDayOrOneForEach() {
        sample()
        phone {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.PLANNING)) }
            fun limit(row: String, minutes: String) {
                onNodeWithText(row).performScrollTo().performClick()
                // More than an hour can be written as minutes too.
                onNode(hasSetTextAction() and hasText("Horas")).performTextReplacement("")
                onNode(hasSetTextAction() and hasText("Minutos")).performTextReplacement(minutes)
                touch("Aceptar")
                waitForIdle()
            }
            limit("Todos los días", "120")
            onNodeWithText("Cada día por separado").performScrollTo().performClick()
            limit("Sábado", "240")
            onNodeWithText("Según el día").assertExists()
            assertEquals(listOf(120, 120, 120, 120, 120, 240, 120), (1..7).map { store.data.settings.minutesPerDay[it] })
            limit("Todos los días", "")
            assertEquals(emptyMap(), store.data.settings.minutesPerDay)
        }
    }

    @Test fun electronicInk() {
        sample()
        phone(look = Look.INK) {
            touch("Meditar")
            shot("ink")
            touch("Siguientes")
            shot("ink-next")
        }
    }

    @Test fun theNewScreensWithLargeText() {
        sample()
        phone(fontScale = 1.8f) {
            runOnIdle {
                done("Leer", 3, 5, 9)
                done("Meditar", 4, 5, 10)
                nav.open(Route.Stats)
            }
            waitForIdle()
            shot("large-stats")
            runOnIdle { nav.open(Route.History("Leer")) }
            waitForIdle()
            shot("large-history")
            runOnIdle { nav.open(Tab.CALENDAR) }
            waitForIdle()
            shot("large-calendar")
            runOnIdle { nav.open(Tab.TODAY) }
            touchIcon("Más opciones")
            touch("Descansar")
            shot("large-rest")
        }
    }

    @Test fun aNewVersionCanBeDownloadedAndNotAskedFor() {
        val updates = object : UpdatesControl {
            override var isOn by mutableStateOf(true)
            override var newer by mutableStateOf<String?>("9.9")
            override val page = "https://example.org/"
            override fun turn(on: Boolean) { isOn = on; newer = null }
        }
        phone(platform = object : Platform.Bare() { override val updates = updates }) {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.ABOUT)) }
            waitForIdle()
            shot("about-updates")
            onNodeWithText("Descargar la 9.9").assertExists()
            touch("Avisar de las versiones nuevas")
            waitForIdle()
            assertFalse(updates.isOn)
            onNodeWithText("Descargar la 9.9").assertDoesNotExist()
        }
        phone {
            runOnIdle { nav.open(Route.SettingsOf(SettingsPart.ABOUT)) }
            waitForIdle()
            onNodeWithText("Versiones nuevas").assertDoesNotExist()
        }
    }
}
