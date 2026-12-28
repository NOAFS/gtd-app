// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.assistant

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Period
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.ProposalKind
import gtd.core.Record
import gtd.core.RecordType
import gtd.core.Routine
import gtd.core.Status
import gtd.core.log.Kinds
import gtd.data.Database
import gtd.desktop.DataKey
import gtd.desktop.FileKey
import gtd.desktop.isWindows
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.RemoteFile
import gtd.sync.RemoteFolder
import gtd.sync.SecretStore
import gtd.sync.Sync
import gtd.sync.SyncException
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val day = LocalDate(2026, 12, 23)

private fun example(db: Database) = db.write {
    fun save(vararg entities: Entity) = entities.forEach(::put)
    save(
        Area("home", "Casa"), Area("health", "Salud"), Project("works", "Obras", day, place = "home"),
        Project("clinic", "Clínica", day, place = "health"), Goal("g", "Correr", day, place = "health"),
        Action("paint", "Pintar", day, place = "works", note = "de blanco"),
        Action("doctor", "Llamar al médico", day, place = "clinic", due = day, note = "SECRETO"),
        Action("gym", "Gimnasio", day, place = "health", routine = mapOf(day to Routine(Cadence.Every(1, Period.DAY, day)))),
        Action("read", "Leer", day, routine = mapOf(day to Routine(Cadence.Every(1, Period.DAY, day)))),
        Action("trip", "Viaje", day, status = mapOf(day to Status.PAUSED)),
        Capture("c", "Idea suelta", day),
    )
    add(Record("r1", "read", RecordType.DONE, day, 0, day))
    add(Record("r2", "gym", RecordType.DONE, day, 0, day))
}

private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

class ToolsTest {
    private val db = Database(BundledSQLiteDriver(), ":memory:") { 1_798_000_000_000 }.also(::example)
    private fun tools(privacy: Privacy = Privacy()) = Tools(db, privacy, day)
    private fun call(name: String, arguments: String = "{}", privacy: Privacy = Privacy()) =
        tools(privacy).call(name, json(arguments), "Claude")
    private fun names(result: JsonObject, list: String) = result.getValue(list).jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }

    @Test
    fun `the assistant does not read what the person cannot see`() {
        // Orders written with letters that no screen shows, as a task from somebody else could bring.
        val hidden = "propose".map { String(Character.toChars(0xE0000 + it.code)) }.joinToString("")
        val joined = "\u200d\u200c".repeat(20)
        db.write {
            put(Capture("odd", "Llamar$hidden a Ana$joined\u3164\u202e", day))
            put(Action("odd", "Comprar$hidden pan 👩\u200d💻 ❤\ufe0f", day, note = "uno\ndos$hidden"))
        }
        assertTrue("\"Llamar a Ana\"" in call("list_inbox").toString(), call("list_inbox").toString())
        val action = call("get_action", """{"id":"odd"}""")
        assertEquals("Comprar pan 👩\u200d💻 ❤\ufe0f", action.getValue("name").jsonPrimitive.content)
        assertEquals("uno\ndos", action.getValue("note").jsonPrimitive.content)
    }

    @Test
    fun `it reads what the app shows`() {
        assertEquals(listOf("Llamar al médico"), names(call("get_today"), "pending"))
        assertEquals(setOf("Leer", "Gimnasio"), names(call("get_today"), "done").toSet())
        assertEquals(setOf("Llamar al médico", "Pintar"), names(call("list_actions"), "actions").toSet())
        assertEquals(listOf("Viaje"), names(call("list_actions", """{"status":"someday"}"""), "actions"))
        assertEquals(listOf("Pintar"), names(call("list_actions", """{"place":"home"}"""), "actions"))
        assertEquals(listOf("Pintar"), names(call("list_actions", """{"text":"BLANCO","status":"all"}"""), "actions"))
        assertEquals("de blanco", call("get_action", """{"id":"paint"}""").getValue("note").jsonPrimitive.content)
        assertEquals(listOf("Obras", "Clínica"), names(call("list_places"), "projects"))
        assertTrue("Idea suelta" in call("list_inbox").toString())
        call("get_history")
    }

    @Test
    fun `what is hidden does not exist, whatever is asked`() {
        val privacy = Privacy(setOf("health"), inbox = true)
        // It is in the inbox too.
        db.write { put(Action("noted", "Recado", day, due = day, inInbox = true)) }
        call("propose_done", """{"id":"doctor"}""")
        call("propose_action", """{"name":"Pedir cita","place":"clinic"}""")
        val asked = listOf(
            "get_today" to "{}", "list_places" to "{}", "get_history" to """{"days":366}""", "list_proposals" to "{}",
        ) + listOf("next", "waiting", "someday", "routines", "all").map { "list_actions" to """{"status":"$it"}""" }
        for ((tool, arguments) in asked) {
            val answer = call(tool, arguments, privacy).toString()
            for (word in listOf("Salud", "Clínica", "médico", "SECRETO", "Gimnasio", "Correr", "cita", "health", "clinic", "Recado")) {
                assertFalse(word in answer, "$tool $arguments: $word")
            }
        }
        assertFailsWith<ToolException> { call("list_inbox", privacy = privacy) }
        val missing = assertFailsWith<ToolException> { call("get_action", """{"id":"nothing"}""", privacy) }.message!!
        for (tool in listOf("get_action", "propose_delete", "propose_done", "propose_change", "propose_someday")) {
            // Not even that it exists is said.
            assertEquals(
                missing.replace("nothing", "doctor"),
                assertFailsWith<ToolException>(tool) { call(tool, """{"id":"doctor"}""", privacy) }.message,
            )
        }
        assertFailsWith<ToolException> { call("list_actions", """{"place":"clinic"}""", privacy) }
        assertFailsWith<ToolException> { call("propose_action", """{"name":"x","place":"health"}""", privacy) }
        for (proposal in db.snapshot.proposals.keys) {
            assertFailsWith<ToolException> { call("withdraw_proposal", """{"proposal_id":"$proposal"}""", privacy) }
        }
    }

    @Test
    fun `nothing it does changes anything but proposals`() {
        val before = Kinds.all.filter { it != Kinds.PROPOSAL }.map { db.snapshot.all(it) } to db.snapshot.records.all.toList()
        val random = Random(1)
        val values = listOf("\"paint\"", "\"doctor\"", "\"\"", "\"2027-01-31\"", "\"health\"", "5", "-1", "null", "[]", "[\"a\",\"b\"]", "[[1]]", "{}", "\"essential\"", "true", "\"${"x".repeat(400)}\"")
        repeat(4_000) {
            val tool = Tools.all.random(random)
            val names = tool.schema.getValue("properties").jsonObject.keys
            val arguments = names.filter { random.nextInt(3) > 0 }.joinToString(",", "{", "}") { "\"$it\":${values.random(random)}" }
            try {
                call(tool.name, arguments)
            } catch (_: ToolException) {
                // It is refused with an explanation, and never with another failure.
            }
            assertTrue(db.snapshot.proposals.size <= Tools.MAX_PROPOSALS)
        }
        assertTrue(db.snapshot.proposals.isNotEmpty())
        assertEquals(before, Kinds.all.filter { it != Kinds.PROPOSAL }.map { db.snapshot.all(it) } to db.snapshot.records.all.toList())
    }

    @Test
    fun `a proposal says who makes it, and cannot disguise itself`() {
        tools().call("propose_change", json("""{"id":"paint","name":"Pin\u202etar\u0007 ","minutes":30,"reason":"a\nb"}"""), "Cla\u202eude\nx")
        val proposal = db.snapshot.proposals.values.single()
        assertEquals(ProposalKind.CHANGE, proposal.kind)
        assertEquals("Pintar", proposal.name)
        assertEquals(30, proposal.minutes)
        assertEquals("Claude x", proposal.by)
        assertFailsWith<ToolException> { call("propose_change", """{"id":"paint","reason":"porque sí"}""") }
        assertFailsWith<ToolException> { call("propose_change", """{"id":"paint","colour":"red"}""") }
        call("withdraw_proposal", """{"proposal_id":"${proposal.id}"}""")
        assertTrue(db.snapshot.proposals.isEmpty())
        // Letters that nobody sees, which another assistant would read, and lines that are not one.
        val hidden = String(Character.toChars(0xE0041))
        call("propose_action", """{"name":"Pan$hidden\u200b\u2028Importancia: baja","note":"👩‍🚀 uno\u2029dos"}""")
        val clean = db.snapshot.proposals.values.single()
        assertEquals("Pan Importancia: baja", clean.name)
        assertEquals("👩‍🚀 uno\ndos", clean.note)
    }

    @Test
    fun `deleting a hidden area does not show what was in it`() {
        val privacy = Privacy(setOf("health"))
        db.write { delete(db.snapshot.areas.getValue("health")) }
        for (tool in listOf("get_today", "list_places", "get_history", "list_actions")) {
            val answer = call(tool, privacy = privacy).toString()
            for (word in listOf("Clínica", "médico", "Gimnasio", "Correr")) assertFalse(word in answer, "$tool: $word")
        }
        assertFailsWith<ToolException> { call("get_action", """{"id":"doctor"}""", privacy) }
    }

    @Test
    fun `nothing new can go in a closed place, and moving or deleting are only suggested`() {
        db.write { put(db.snapshot.projects.getValue("works").copy(status = mapOf(day to Status.CLOSED))) }
        assertFailsWith<ToolException> { call("propose_action", """{"name":"x","place":"works"}""") }
        assertTrue(db.snapshot.proposals.isEmpty())
        call("propose_change", """{"id":"doctor","place":"works"}""")
        call("propose_delete", """{"id":"doctor","reason":"Ya no hace falta"}""")
        assertEquals(setOf(ProposalKind.CHANGE, ProposalKind.DELETE), db.snapshot.proposals.values.map { it.kind }.toSet())
        assertTrue("doctor" in db.snapshot.actions)
    }
}

class McpTest {
    private val asked = ArrayList<Pair<String, String>>()
    private val mcp = Mcp("1") { tool, arguments, by ->
        asked += tool to by
        if (tool == "list_inbox") throw ToolException("no") else arguments
    }

    private fun ask(text: String) = mcp.answer(text)?.also { assertFalse('\n' in it) }?.let(::json)
    private fun modern(method: String, extra: String = "", version: String = Mcp.MODERN) = ask(
        """{"jsonrpc":"2.0","id":"a","method":"$method","params":{$extra"_meta":{"io.modelcontextprotocol/protocolVersion":"$version","io.modelcontextprotocol/clientInfo":{"name":"new"}}}}""",
    )!!

    @Test
    fun `it speaks the earlier versions`() {
        val hello = ask("""{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18","clientInfo":{"name":"old"}}}""")!!
        assertEquals("2025-06-18", hello.getValue("result").jsonObject.getValue("protocolVersion").jsonPrimitive.content)
        assertNull(ask("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val tools = ask("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")!!.getValue("result").jsonObject.getValue("tools").jsonArray
        assertEquals(Tools.all.map { it.name }, tools.map { it.jsonObject.getValue("name").jsonPrimitive.content })
        val done = ask("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_today"}}""")!!.getValue("result").jsonObject
        assertFalse("resultType" in done)
        assertEquals("get_today" to "old", asked.single())
        ask("""{"jsonrpc":"2.0","id":3,"method":"ping"}""")!!.getValue("result")
    }

    @Test
    fun `it speaks the version without a greeting`() {
        val found = modern("server/discover").getValue("result").jsonObject
        assertEquals("complete", found.getValue("resultType").jsonPrimitive.content)
        assertEquals(Mcp.MODERN, found.getValue("supportedVersions").jsonArray.first().jsonPrimitive.content)
        val called = modern("tools/call", """"name":"list_inbox","arguments":{},""").getValue("result").jsonObject
        assertEquals("true", called.getValue("isError").jsonPrimitive.content)
        assertEquals("list_inbox" to "new", asked.single())
        assertEquals("-32022", modern("tools/list", version = "1900-01-01").getValue("error").jsonObject.getValue("code").jsonPrimitive.content)
    }

    @Test
    fun `nonsense gets an error and not a fall`() {
        for ((text, code) in listOf(
            "{" to -32700, "[]" to -32600, "{}" to -32600, """{"id":1,"method":"x"}""" to -32601, """{"id":{},"method":"x"}""" to -32600,
            """{"id":1,"method":"tools/call","params":[]}""" to -32602, """{"id":1,"method":"tools/call","params":{"name":"rm"}}""" to -32602,
            """{"id":1,"method":"tools/call","params":{"name":"get_today","arguments":[]}}""" to -32602, "\"x\"" to -32600,
            """{"id":1,"method":"server/discover"}""" to -32601,
        )) {
            assertEquals(JsonPrimitive(code), ask(text)!!.getValue("error").jsonObject["code"], text)
        }
        assertNull(ask("""{"id":1,"result":{}}"""))
        assertTrue(asked.isEmpty())
        val deep = "[".repeat(200_000)
        assertEquals(JsonPrimitive(-32700), ask(deep + "]".repeat(200_000))!!.getValue("error").jsonObject["code"])
    }
}

class LocalApiTest {
    private val api = LocalApi(0, "token") { tool, arguments, _ -> if (tool == "list_inbox") throw ToolException("no") else arguments }

    private fun ask(path: String, method: String, body: String? = null, token: String = "token"): Pair<Int, String> {
        val connection = URI("http://127.0.0.1:${api.port}$path").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.encodeToByteArray()) }
        }
        val code = connection.responseCode
        return code to (if (code < 400) connection.inputStream else connection.errorStream).readBytes().decodeToString()
    }

    /** By hand, because Java does not let one choose these headers. */
    private fun raw(vararg headers: String): Int = Socket("127.0.0.1", api.port).use {
        it.getOutputStream().write((listOf("GET /v1 HTTP/1.1") + headers + listOf("Connection: close", "", "")).joinToString("\r\n").encodeToByteArray())
        it.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
    }

    @Test
    fun `only who has the token gets in, and never a page`() = api.use {
        val token = "Authorization: Bearer token"
        assertEquals(200, raw("Host: 127.0.0.1:${api.port}", token))
        assertEquals(200, raw("Host: localhost:${api.port}", token))
        assertEquals(401, raw("Host: localhost:${api.port}"))
        assertEquals(401, ask("/v1/get_today", "POST", "{}", token = "other").first)
        assertEquals(403, raw("Host: evil.example:${api.port}", token), "A name that points to this computer")
        assertEquals(403, raw("Host: localhost:${api.port}", "Origin: https://evil.example", token))
        assertEquals(403, raw("Host: localhost:${api.port}", "Origin: null", token))
    }

    @Test
    fun `it answers like the assistant`() = api.use {
        assertEquals(200 to """{"text":"ñ"}""", ask("/v1/list_actions", "POST", """{"text":"ñ"}"""))
        assertEquals(400 to """{"error":"no"}""", ask("/v1/list_inbox", "POST", "{}"))
        assertEquals(400, ask("/v1/get_today", "POST", "[]").first)
        assertEquals(405, ask("/v1/get_today", "GET").first)
        assertEquals(404, ask("/v1/other", "POST", "{}").first)
        assertEquals(404, ask("/", "GET").first)
        assertEquals(413, ask("/v1/get_today", "POST", " ".repeat(70_000)).first)
    }
}

/** A folder in memory, shared by the phone and the computer. */
private class MemoryFolder : RemoteFolder {
    val files = sortedMapOf<String, ByteArray>()
    var isDown = false
    override val serverTime: Long? get() = null
    private fun check() { if (isDown) throw SyncException(Problem.Offline) }
    override fun list(path: String): List<RemoteFile>? {
        check()
        val prefix = if (path.isEmpty()) "" else "$path/"
        val inside = files.filterKeys { it.startsWith(prefix) }
        return inside.keys.map { it.removePrefix(prefix).substringBefore('/') }.distinct().map { name ->
            val bytes = files[prefix + name]
            RemoteFile(name, bytes == null, bytes?.size?.toLong() ?: 0, null)
        }
    }
    override fun get(path: String): ByteArray? { check(); return files[path] }
    override fun create(path: String, bytes: ByteArray): Boolean { check(); return files.putIfAbsent(path, bytes) == null }
    override fun delete(path: String) { check(); files.remove(path) }
    override fun deleteIfEmpty() = Unit
    override fun makeFolder(path: String) = check()
}

class SessionTest {
    private val account = Account("https://x/", "ana", "p", "GTD")
    private val folder = MemoryFolder()
    private val phone = Database(BundledSQLiteDriver(), ":memory:", System::currentTimeMillis).also(::example)
    private val phoneSync = Sync(phone, object : SecretStore {
        var secret: String? = null
        override fun load() = secret
        override fun save(secret: String?) { this.secret = secret }
    }, open = { folder })

    /** Never with the keyring of whoever runs the tests. */
    private fun session(home: File, open: (Account) -> RemoteFolder = { folder }, now: () -> Long = System::currentTimeMillis) =
        Session(home, open, now) { files -> DataKey(files) { FileKey(files, "data-system.key") } }

    private fun connected(home: File) = session(home).also { session ->
        assertNull(phoneSync.create(account, "una clave larga de prueba").problem)
        session.use { _, sync -> assertNull(sync.join(account, "una clave larga de prueba").problem) }
    }

    @Test
    fun `a proposal reaches the phone, and what the phone does reaches the assistant`() {
        val home = Files.createTempDirectory("gtd").toFile()
        val session = connected(home)
        assertFalse("warning" in session.call("propose_action", json("""{"name":"Comprar pintura","place":"works"}"""), "Claude"))
        assertNull(phoneSync.sync().problem)
        assertEquals("Comprar pintura", phone.snapshot.proposals.values.single().name)
        assertEquals(5, phone.snapshot.actions.size)

        folder.isDown = true
        val late = session.call("propose_action", json("""{"name":"Otra"}"""), "Claude")
        assertTrue("not reached the phone" in late.getValue("warning").jsonPrimitive.content)
        folder.isDown = false
        session.use { _, sync -> sync.sync() }
        phoneSync.sync()
        assertEquals(2, phone.snapshot.proposals.size)

        phone.write { delete(before.proposals.values.first()) }
        phoneSync.sync()
        val later = session(home, now = { System.currentTimeMillis() + 120_000 })
        assertEquals(1, (later.call("list_proposals", json("{}"), "").getValue("proposals") as JsonArray).size)
        home.deleteRecursively()
    }

    @Test
    fun `nobody else can read it, and disconnecting deletes it`() {
        val home = File(Files.createTempDirectory("gtd").toFile(), "inside")
        val session = connected(home)
        session.change { it.copy(privatePlaces = setOf("health")) }
        // Windows has the permissions of the folder of its user.
        if (!isWindows) assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(home.toPath())))
        for (name in listOf("sync.secret", "settings.json", "data.key", "data-system.key")) {
            if (!isWindows) assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(File(home, name).toPath())))
        }
        assertFalse("médico" in session.call("get_today", json("{}"), "").toString())
        session.forget()
        assertEquals(setOf("lock", "settings.json"), home.list()!!.toSet(), "Only the ids of what is hidden stay")
        assertFailsWith<ToolException> { session.call("get_today", json("{}"), "") }
        home.parentFile.deleteRecursively()
    }

    @Test
    fun `what was hidden is still hidden after connecting again`() {
        val home = Files.createTempDirectory("gtd").toFile()
        val session = connected(home)
        session.change { it.copy(privatePlaces = setOf("health"), privateInbox = true, token = "t") }
        session.forget()
        assertNull(session.settings.token)
        session.use { _, sync -> assertNull(sync.join(account, "una clave larga de prueba").problem) }
        val today = session.call("list_actions", json("""{"status":"all"}"""), "").toString()
        assertTrue("Pintar" in today)
        assertFalse("médico" in today)
        assertFailsWith<ToolException> { session.call("list_inbox", json("{}"), "") }
        home.deleteRecursively()
    }

    @Test
    fun `hiding two things at once hides both`() {
        val home = Files.createTempDirectory("gtd").toFile()
        val names = List(40) { "$it" }
        names.map { name -> kotlin.concurrent.thread { session(home).change { it.copy(privatePlaces = it.privatePlaces + name) } } }.forEach { it.join() }
        assertEquals(names.toSet(), session(home).settings.privatePlaces)
        home.deleteRecursively()
    }

    @Test
    fun `several assistants at once do not get in each other's way`() {
        val home = Files.createTempDirectory("gtd").toFile()
        connected(home)
        val threads = List(4) { n ->
            kotlin.concurrent.thread {
                val own = session(home)
                repeat(5) { own.call("propose_action", json("""{"name":"$n $it"}"""), "") }
            }
        }
        threads.forEach { it.join() }
        phoneSync.sync()
        assertEquals(20, phone.snapshot.proposals.size)
        home.deleteRecursively()
    }

    /** The folder [root] of the shared one. */
    private fun at(root: String) = object : RemoteFolder by folder {
        private fun full(path: String) = listOf(root, path).filter { it.isNotEmpty() }.joinToString("/")
        override fun list(path: String) = folder.list(full(path))
        override fun get(path: String) = folder.get(full(path))
        override fun create(path: String, bytes: ByteArray) = folder.create(full(path), bytes)
        override fun delete(path: String) = folder.files.keys.filter { it == full(path) || it.startsWith(full(path) + "/") }.forEach(folder::delete)
    }

    @Test
    fun `it finds the folder that the phone moved, and follows it if it moves again`() {
        val home = Files.createTempDirectory("gtd").toFile()
        val sync = Sync(phone, object : SecretStore {
            var secret: String? = null
            override fun load() = secret
            override fun save(secret: String?) { this.secret = secret }
        }, open = { at(it.folder) })
        val usual = account.copy(folder = Sync.OWN_FOLDER)
        assertNull(sync.create(usual, "una clave larga de prueba").problem)
        assertNull(sync.moveTo("Datos/Urdimbre").problem)
        var later = 0L
        val session = session(home, { at(it.folder) }) { System.currentTimeMillis() + later }
        session.use { _, own ->
            assertEquals("Datos/Urdimbre", whereTheDataAre(own, usual, isSure = false)?.folder)
            // Said as the folder that was chosen on the phone, or whole.
            assertEquals("Datos/Urdimbre", whereTheDataAre(own, usual.copy(folder = "Datos"), isSure = true)?.folder)
            assertEquals("Datos/Urdimbre", whereTheDataAre(own, usual.copy(folder = "Datos/Urdimbre"), isSure = true)?.folder)
            assertNull(whereTheDataAre(own, usual.copy(folder = "Fotos"), isSure = true))
            assertNull(own.join(usual.copy(folder = "Datos/Urdimbre"), "una clave larga de prueba").problem)
        }
        assertFalse(session.needsConnecting)
        assertNull(sync.moveTo("Otra/Urdimbre").problem)
        later = 120_000
        assertFalse("warning" in session.call("propose_action", json("""{"name":"Comprar pintura"}"""), "Claude"))
        assertEquals("Otra/Urdimbre", session.use { _, own -> own.status.account?.folder })
        assertNull(sync.sync().problem)
        assertEquals("Comprar pintura", phone.snapshot.proposals.values.single().name)
        home.deleteRecursively()
    }

    /** What the versions until 0.3.23 kept: the same, without encryption and with another name for the secrets. */
    private fun oldHome(): File {
        val home = Files.createTempDirectory("gtd").toFile()
        val secretFile = File(home, "secret.json")
        assertNull(phoneSync.create(account, "una clave larga de prueba").problem)
        Database(BundledSQLiteDriver(), File(home, "gtd.db").path, System::currentTimeMillis).use { db ->
            val secrets = object : SecretStore {
                override fun load() = if (secretFile.exists()) secretFile.readText() else null
                override fun save(secret: String?) = secretFile.writeText(secret!!)
            }
            assertNull(Sync(db, secrets, open = { folder }).join(account, "una clave larga de prueba").problem)
            db.write { put(Proposal("old", day, name = "Comprar pintura")) }
        }
        File(home, "settings.json").writeText("""{"privatePlaces":["health"],"token":"t"}""")
        return home
    }

    private fun filesThatSay(home: File, text: String) = home.walk().filter { it.isFile && text in it.readText(Charsets.ISO_8859_1) }.map { it.name }.toList()

    @Test
    fun `what an earlier version kept is encrypted, and it goes on connected`() {
        val home = oldHome()
        val secrets = File(home, "secret.json").readText()
        assertTrue(filesThatSay(home, "Pintar").isNotEmpty())
        assertEquals(listOf("secret.json"), filesThatSay(home, secrets))
        val session = session(home)
        assertTrue(session.isConnected)
        val all = session.call("list_actions", json("""{"status":"all"}"""), "").toString()
        assertTrue("Pintar" in all)
        assertFalse("médico" in all, "What was hidden is still hidden")
        assertEquals(1, (session.call("list_proposals", json("{}"), "").getValue("proposals") as JsonArray).size)
        assertFalse("warning" in session.call("propose_action", json("""{"name":"Otra"}"""), ""))
        phoneSync.sync()
        assertEquals(2, phone.snapshot.proposals.size, "What had not been sent is not lost")
        for (text in listOf("Pintar", "Comprar pintura", secrets)) assertEquals(emptyList(), filesThatSay(home, text), text)
        assertFalse(File(home, "secret.json").exists())
        home.deleteRecursively()
    }

    @Test
    fun `cut off between the data and the secrets, it goes on the next time`() {
        val home = oldHome()
        val kept = File(home, "secret.json").readText()
        session(home).use { _, _ -> }
        // As if the light had gone just before deleting it, and before writing the new one.
        for (isWritten in listOf(true, false)) {
            File(home, "secret.json").writeText(kept)
            if (!isWritten) File(home, "sync.secret").delete()
            assertFalse("warning" in session(home).call("propose_action", json("""{"name":"$isWritten"}"""), ""))
            assertFalse(File(home, "secret.json").exists())
        }
        home.deleteRecursively()
    }

    @Test
    fun `without the key it says what to do, and connecting again is enough`() {
        val home = Files.createTempDirectory("gtd").toFile()
        val session = connected(home)
        session.change { it.copy(privatePlaces = setOf("health")) }
        File(home, "data-system.key").delete()
        assertTrue("connect again" in assertFailsWith<ToolException> { session.call("get_today", json("{}"), "") }.message!!)
        session.forget()
        assertFalse(session.isConnected)
        session.use { _, sync -> assertNull(sync.join(account, "una clave larga de prueba").problem) }
        val all = session.call("list_actions", json("""{"status":"all"}"""), "").toString()
        assertTrue("Pintar" in all && "médico" !in all)
        home.deleteRecursively()
    }

    @Test
    fun `leaves an example for the test with real programs`() {
        val home = File(System.getProperty("example") ?: return)
        connected(home)
    }
}
