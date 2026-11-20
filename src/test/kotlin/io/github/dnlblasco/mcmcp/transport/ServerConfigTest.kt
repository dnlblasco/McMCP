package io.github.dnlblasco.mcmcp.transport

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ServerConfigTest {
    @TempDir
    lateinit var dir: Path

    private val path get() = dir.resolve("config/mcmcp.json")

    @Test
    fun `generates a token once and keeps it`() {
        val first = ServerConfig.loadOrCreate(path)
        assertTrue(first.token.length >= 40)
        assertEquals(ServerConfig.DEFAULT_PORT, first.port)
        assertEquals(first.token, ServerConfig.loadOrCreate(path).token)
    }

    @Test
    fun `fills in a missing token and keeps the port`() {
        Files.createDirectories(path.parent)
        Files.writeString(path, """{"port": 4321}""")
        val config = ServerConfig.loadOrCreate(path)
        assertEquals(4321, config.port)
        assertTrue(config.token.isNotBlank())
    }

    @Test
    fun `invalid json fails without quoting the file`() {
        Files.createDirectories(path.parent)
        Files.writeString(path, """{"token": "hunter2" oops""")
        val error = assertThrows(IllegalStateException::class.java) { ServerConfig.loadOrCreate(path) }
        assertFalse(error.stackTraceToString().contains("hunter2"))
    }

    @Test
    fun `token is not required by default`() {
        assertFalse(ServerConfig.loadOrCreate(path).requireToken)
    }

    @Test
    fun `token requirement can be enabled`() {
        Files.createDirectories(path.parent)
        Files.writeString(path, """{"requireToken": true}""")
        assertTrue(ServerConfig.loadOrCreate(path).requireToken)
    }

    @Test
    fun `toString hides the token`() {
        assertFalse(ServerConfig(1, true, "hunter2").toString().contains("hunter2"))
    }
}
