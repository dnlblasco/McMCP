package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatToolsTest {
    private val sent = mutableListOf<String>()
    private val chat = RingBuffer<ChatEntry>(10).apply { add(ChatEntry("system", null, "old message")) }

    private fun args(key: String, value: String) = JsonObject().apply { addProperty(key, value) }

    @Test
    fun `sends a chat message`() {
        ChatSendTool(sent::add).call(args("message", "  hello  "))
        assertEquals(listOf("hello"), sent)
    }

    @Test
    fun `refuses commands, blanks and oversized messages`() {
        val tool = ChatSendTool(sent::add)
        listOf("/op me", "   ", "a".repeat(257), "two\nlines").forEach {
            assertThrows(ToolException::class.java) { tool.call(args("message", it)) }
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `strips the slash and returns only messages received afterwards`() {
        val tool = CommandRunTool(chat, sent::add) { chat.add(ChatEntry("system", null, "Set the time")) }
        val result = tool.call(args("command", "/time set day")).text
        assertEquals(listOf("time set day"), sent)
        assertTrue(result.contains("Set the time"))
        assertFalse(result.contains("old message"))
    }

    @Test
    fun `explains an empty response`() {
        val tool = CommandRunTool(chat, sent::add) {}
        assertTrue(tool.call(args("command", "say")).text.contains("No messages arrived"))
    }
}
