package io.github.dnlblasco.mcmcp.transport

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Stateless Streamable HTTP endpoint, bound to the loopback interface.
 *
 * [handler] receives a request body and returns the response body, or null if there is none.
 */
class McpHttpServer(
    private val requestedPort: Int,
    /** Bearer token clients must send, or null to accept unauthenticated requests. */
    private val token: String?,
    private val handler: (String) -> String?,
) {
    private var server: HttpServer? = null
    private var executor: ExecutorService? = null

    /** The port actually bound. Differs from the requested one only when that was 0. */
    val port: Int get() = checkNotNull(server) { "Server is not running" }.address.port

    @Synchronized
    fun start() {
        check(server == null) { "Server is already running" }
        val http = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort), 0)
        val pool = Executors.newCachedThreadPool { task ->
            Thread(task, "McMCP-HTTP").apply { isDaemon = true }
        }
        http.executor = pool
        http.createContext("/") { exchange -> 
            // HttpExchange only became AutoCloseable after Java 8.
            try {
                handle(exchange)
            } finally {
                exchange.close()
            }
         }
        http.start()
        server = http
        executor = pool
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
        executor?.shutdownNow()
        server = null
        executor = null
    }

    private fun handle(exchange: HttpExchange) {
        val headers = exchange.requestHeaders
        when {
            !isAllowedHost(headers.getFirst("Host")) -> exchange.reply(403)
            !isAllowedOrigin(headers.getFirst("Origin")) -> exchange.reply(403)
            !isAuthorized(headers.getFirst("Authorization")) -> {
                exchange.responseHeaders.set("WWW-Authenticate", "Bearer")
                exchange.reply(401)
            }
            exchange.requestURI.path != "/mcp" -> exchange.reply(404)
            exchange.requestMethod != "POST" -> {
                exchange.responseHeaders.set("Allow", "POST")
                exchange.reply(405)
            }
            else -> {
                val body = readAtMost(exchange.requestBody, MAX_BODY_BYTES + 1)
                if (body.size > MAX_BODY_BYTES) return exchange.reply(413)
                val response = handler(body.toString(Charsets.UTF_8)) ?: return exchange.reply(202)
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.reply(200, response.toByteArray())
            }
        }
    }

    private fun readAtMost(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isAllowedHost(host: String?) =
        host != null && LOCAL_HOSTS.any { host.equals("$it:$port", ignoreCase = true) }

    // Non-browser clients send no Origin. Browsers always do on cross-origin requests.
    private fun isAllowedOrigin(origin: String?): Boolean {
        if (origin == null) return true
        val host = runCatching { URI(origin).host }.getOrNull() ?: return false
        return host.lowercase() in LOCAL_HOSTS
    }

    private fun isAuthorized(header: String?): Boolean {
        if (token == null) return true
        if (header == null || !header.startsWith("Bearer ", ignoreCase = true)) return false
        return MessageDigest.isEqual(header.substring(7).toByteArray(), token.toByteArray())
    }

    private fun HttpExchange.reply(status: Int, body: ByteArray? = null) {
        if (body == null) {
            sendResponseHeaders(status, -1)
        } else {
            sendResponseHeaders(status, body.size.toLong())
            responseBody.write(body)
        }
    }

    private companion object {
        const val MAX_BODY_BYTES = 1024 * 1024
        val LOCAL_HOSTS = setOf("127.0.0.1", "localhost")
    }
}
