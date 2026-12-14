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

    private val path get() = dir.resolve("config/mcmcp.toml")

    private fun load(content: String): ServerConfig {
        Files.createDirectories(path.parent)
        Files.writeString(path, content)
        return ServerConfig.loadOrCreate(path)
    }

    @Test
    fun `generates a token once and keeps it`() {
        val first = ServerConfig.loadOrCreate(path)
        assertTrue(first.token.length >= 40)
        assertEquals(ServerConfig.DEFAULT_PORT, first.port)
        assertEquals(first.token, ServerConfig.loadOrCreate(path).token)
    }

    @Test
    fun `fills in missing values and keeps the rest`() {
        val config = load("port = 4321")
        assertEquals(4321, config.port)
        assertTrue(config.token.isNotBlank())
        assertEquals(config.token, ServerConfig.loadOrCreate(path).token)
    }

    @Test
    fun `token is not required by default`() {
        assertFalse(ServerConfig.loadOrCreate(path).requireToken)
    }

    @Test
    fun `reads hand written toml`() {
        val config = load(
            """
            # a comment
            port = 4000   # trailing comment
            requireToken = true
            token = 'abc'
            disabledCategories = [
                "chat",
                "commands", # trailing comma
            ]
            disabledTools = []
            """.trimIndent(),
        )
        assertEquals(4000, config.port)
        assertTrue(config.requireToken)
        assertEquals("abc", config.token)
        assertEquals(setOf("chat", "commands"), config.disabledCategories)
    }

    @Test
    fun `round trips every value`() {
        ServerConfig(1234, true, "a\"b\\c#d", setOf("play"), setOf("goto", "map")).save(path)
        val config = ServerConfig.loadOrCreate(path)
        assertEquals(1234, config.port)
        assertEquals("a\"b\\c#d", config.token)
        assertEquals(setOf("play"), config.disabledCategories)
        assertEquals(setOf("goto", "map"), config.disabledTools)
    }

    @Test
    fun `syntax errors point at the line without quoting the file`() {
        val error = assertThrows(IllegalStateException::class.java) { load("port = 1\ntoken = \"hunter2\" oops") }
        assertTrue("line 2" in error.message!!)
        assertFalse(error.stackTraceToString().contains("hunter2"))
    }

    @Test
    fun `wrong types and ports are rejected`() {
        assertThrows(IllegalStateException::class.java) { load("port = \"abc\"") }
        assertThrows(IllegalStateException::class.java) { load("port = 70000") }
        assertThrows(IllegalStateException::class.java) { load("disabledTools = [1]") }
    }

    @Test
    fun `toString hides the token`() {
        assertFalse(ServerConfig(1, true, "hunter2").toString().contains("hunter2"))
    }
}
