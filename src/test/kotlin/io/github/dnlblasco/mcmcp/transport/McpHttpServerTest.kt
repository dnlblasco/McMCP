package io.github.dnlblasco.mcmcp.transport

import java.net.Socket
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class McpHttpServerTest {
    private val server = McpHttpServer(0, "test-token") { body -> body.takeUnless { it == "notify" } }

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    // Raw sockets, because java.net.http.HttpClient does not allow overriding Host.
    private fun send(
        method: String = "POST",
        path: String = "/mcp",
        host: String = "127.0.0.1:${server.port}",
        auth: String? = "Bearer test-token",
        origin: String? = null,
        body: String = "hello",
    ): String = Socket("127.0.0.1", server.port).use { socket ->
        socket.soTimeout = 5000
        val request = buildString {
            append("$method $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n")
            auth?.let { append("Authorization: $it\r\n") }
            origin?.let { append("Origin: $it\r\n") }
            append("Content-Length: ${body.length}\r\n\r\n$body")
        }
        socket.getOutputStream().write(request.toByteArray())
        val input = socket.getInputStream().bufferedReader()
        val status = input.readLine().split(" ")[1]
        var length = 0
        while (true) {
            val line = input.readLine()
            if (line.isNullOrEmpty()) break
            if (line.startsWith("Content-length:", ignoreCase = true)) length = line.substringAfter(":").trim().toInt()
        }
        val chars = CharArray(length)
        var read = 0
        while (read < length) read += input.read(chars, read, length - read)
        "$status ${String(chars)}".trim()
    }

    @Test
    fun `valid request reaches the handler`() = assertEquals("200 hello", send())

    @Test
    fun `no response body means 202`() = assertEquals("202", send(body = "notify"))

    @Test
    fun `missing or wrong token is unauthorized`() {
        assertEquals("401", send(auth = null, body = ""))
        assertEquals("401", send(auth = "Bearer wrong", body = ""))
        assertEquals("401", send(auth = "test-token", body = ""))
    }

    @Test
    fun `without a token requests are accepted but host and origin are still checked`() {
        server.stop()
        val open = McpHttpServer(0, null) { it }
        open.start()
        try {
            fun status(origin: String?) = Socket("127.0.0.1", open.port).use { socket ->
                socket.soTimeout = 5000
                val originLine = origin?.let { "Origin: $it\r\n" }.orEmpty()
                socket.getOutputStream().write(
                    "POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:${open.port}\r\n${originLine}Content-Length: 2\r\n\r\nhi".toByteArray(),
                )
                socket.getInputStream().bufferedReader().readLine().split(" ")[1]
            }
            assertEquals("200", status(null))
            assertEquals("403", status("https://evil.example"))
        } finally {
            open.stop()
        }
    }

    @Test
    fun `foreign host is forbidden`() = assertEquals("403", send(host = "evil.example:${server.port}", body = ""))

    @Test
    fun `foreign origin is forbidden`() {
        assertEquals("403", send(origin = "https://evil.example", body = ""))
        assertEquals("403", send(origin = "null", body = ""))
    }

    @Test
    fun `local origin is allowed`() = assertTrue(send(origin = "http://localhost:6274").startsWith("200"))

    @Test
    fun `only POST on the mcp path is served`() {
        assertEquals("405", send(method = "GET", body = ""))
        assertEquals("404", send(path = "/other", body = ""))
    }
}
