package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.ToolException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LogsReadToolTest {
    private val buffer = RingBuffer<LogEntry>(10).apply {
        add(LogEntry("10:00:00", LogLevel.INFO, "Game", "starting"))
        add(LogEntry("10:00:01", LogLevel.ERROR, "Game", "texture missing"))
        add(LogEntry("10:00:02", LogLevel.INFO, "Auth", "using token super-secret-token"))
    }
    private val tool = LogsReadTool(buffer) { listOf("super-secret-token") }

    private fun entries(arguments: String) = JsonParser
        .parseString(tool.call(JsonParser.parseString(arguments).asJsonObject).text)
        .asJsonObject.getAsJsonArray("entries").map { it.asString }

    @Test
    fun `filters by minimum level`() {
        assertEquals(listOf("10:00:01 [ERROR] (Game) texture missing"), entries("""{"level":"WARN"}"""))
    }

    @Test
    fun `filters by text`() {
        assertEquals(1, entries("""{"filter":"TEXTURE"}""").size)
    }

    @Test
    fun `redacts known secrets`() {
        val text = entries("{}").joinToString()
        assertFalse(text.contains("super-secret-token"))
        assertTrue(text.contains("<redacted>"))
    }

    @Test
    fun `secrets cannot be probed through the filter`() {
        assertTrue(entries("""{"filter":"super-sec"}""").isEmpty())
    }

    @Test
    fun `redacts anything shaped like a jwt`() {
        assertEquals("a <redacted> b", redactor(emptyList())("a eyJhbGci.eyJzdWIi.c2ln b"))
    }

    @Test
    fun `rejects invalid arguments`() {
        assertThrows(ToolException::class.java) { entries("""{"lines":0}""") }
        assertThrows(ToolException::class.java) { entries("""{"level":"LOUD"}""") }
    }
}
