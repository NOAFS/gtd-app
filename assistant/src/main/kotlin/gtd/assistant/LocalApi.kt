// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.assistant

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The same as [Mcp] for scripts and other programs of this computer. It only listens to the
 * computer itself, and asks for a password in each request.
 *
 * `GET /v1` says what there is, and `POST /v1/<name>` uses it, with the arguments in JSON.
 */
class LocalApi(port: Int, private val token: String, private val call: (String, JsonObject, String) -> JsonObject) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0)
    private val threads = Executors.newFixedThreadPool(2) { Thread(it).apply { isDaemon = true } }
    val port: Int get() = server.address.port

    init {
        server.executor = threads
        server.createContext("/") { exchange -> exchange.use(::handle) }
        server.start()
    }

    private fun handle(exchange: HttpExchange) {
        val (code, answer) = try {
            answer(exchange)
        } catch (e: ToolException) {
            400 to problem(e.message.orEmpty())
        } catch (e: Exception) {
            System.err.println("The request failed: ${traceOf(e)}")
            500 to problem("It failed")
        }
        val bytes = answer.toString().encodeToByteArray()
        exchange.responseHeaders["Content-Type"] = "application/json; charset=utf-8"
        exchange.responseHeaders["X-Content-Type-Options"] = "nosniff"
        exchange.responseHeaders["Cache-Control"] = "no-store"
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    private fun answer(exchange: HttpExchange): Pair<Int, JsonElement> {
        val headers = exchange.requestHeaders
        // A page open in the browser can reach this computer. It is given away by Origin, or by a
        // name in Host that someone has pointed here.
        if ("Origin" in headers || headers.getFirst("Host") !in setOf("127.0.0.1:$port", "localhost:$port")) {
            return 403 to problem("Pages cannot use this")
        }
        val given = headers.getFirst("Authorization").orEmpty().removePrefix("Bearer ")
        if (!MessageDigest.isEqual(given.encodeToByteArray(), token.encodeToByteArray())) return 401 to problem("The token is not valid")
        val path = exchange.requestURI.path.trimEnd('/')
        if (path == "/v1" && exchange.requestMethod == "GET") return 200 to description
        val name = path.removePrefix("/v1/")
        if (name == path || Tools.all.none { it.name == name }) return 404 to problem("There is nothing here")
        if (exchange.requestMethod != "POST") return 405 to problem("Use POST")
        val body = exchange.requestBody.readNBytes(MAX_BYTES + 1)
        if (body.size > MAX_BYTES) return 413 to problem("Too long")
        val arguments = try {
            if (body.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(body.decodeToString()) as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: return 400 to problem("The body has to be a JSON object")
        return 200 to call(name, arguments, headers.getFirst("X-Client-Name") ?: "API")
    }

    private fun problem(text: String) = buildJsonObject { put("error", text) }

    private val description = buildJsonObject {
        putJsonArray("tools") {
            for (tool in Tools.all) addJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("arguments", tool.schema)
            }
        }
    }

    override fun close() {
        server.stop(0)
        threads.shutdown()
    }

    private companion object {
        const val MAX_BYTES = 64 * 1024
    }
}
