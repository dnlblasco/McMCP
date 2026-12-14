package io.github.dnlblasco.mcmcp.protocol

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class McpHandlerTest {
    private fun tool(name: String, body: () -> ToolResult) = object : Tool {
        override val name = name
        override val description = "test"
        override val inputSchema = JsonObject()
        override fun call(arguments: JsonObject) = body()
    }

    private val handler = McpHandler(
        "1.2.3",
        listOf(
            tool("ok") { ToolResult("fine") },
            tool("expected") { throw ToolException("no world loaded") },
            tool("crash") { error("secret detail") },
        ),
    )

    private fun request(method: String, params: String = "{}") = JsonParser.parseString(
        handler.handle("""{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""")!!,
    ).asJsonObject

    private fun call(name: String) = request("tools/call", """{"name":"$name"}""").getAsJsonObject("result")
    private fun JsonObject.text() = getAsJsonArray("content")[0].asJsonObject["text"].asString
    private fun JsonObject.errorCode() = getAsJsonObject("error")["code"].asInt

    @Test
    fun `initialize echoes a supported version`() {
        val result = request("initialize", """{"protocolVersion":"2025-06-18"}""").getAsJsonObject("result")
        assertEquals("2025-06-18", result["protocolVersion"].asString)
        assertEquals("1.2.3", result.getAsJsonObject("serverInfo")["version"].asString)
    }

    @Test
    fun `initialize falls back to the latest version`() {
        val result = request("initialize", """{"protocolVersion":"1900-01-01"}""").getAsJsonObject("result")
        assertEquals("2025-11-25", result["protocolVersion"].asString)
    }

    @Test
    fun `ping returns an empty result`() {
        assertEquals(JsonObject(), request("ping").getAsJsonObject("result"))
    }

    @Test
    fun `lists registered tools`() {
        val names = request("tools/list").getAsJsonObject("result").getAsJsonArray("tools")
            .map { it.asJsonObject["name"].asString }
        assertEquals(listOf("ok", "expected", "crash"), names)
    }

    @Test
    fun `calls a tool`() {
        assertEquals("fine", call("ok").text())
        assertFalse(call("ok")["isError"].asBoolean)
    }

    @Test
    fun `tool exceptions become error results`() {
        assertTrue(call("expected")["isError"].asBoolean)
        assertEquals("no world loaded", call("expected").text())
    }

    @Test
    fun `unexpected exceptions do not leak their message`() {
        assertTrue(call("crash")["isError"].asBoolean)
        assertFalse(call("crash").text().contains("secret detail"))
    }

    @Test
    fun `unknown tools and methods are rejected`() {
        assertEquals(-32602, request("tools/call", """{"name":"nope"}""").errorCode())
        assertEquals(-32601, request("nope").errorCode())
    }

    @Test
    fun `controlling tools can be refused while the others keep working`() {
        var ran = false
        val control = object : Tool {
            override val name = "act"
            override val description = "test"
            override val inputSchema = JsonObject()
            override val controlsGame = true
            override fun call(arguments: JsonObject) = ToolResult("acted").also { ran = true }
        }
        val gated = McpHandler("1", listOf(control, tool("read") { ToolResult("read") }), beforeControl = {
            throw ToolException("disabled")
        })
        fun text(name: String) = gated.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name"}}""")!!
        assertTrue(text("act").contains("disabled"))
        assertFalse(ran)
        assertTrue(text("read").contains("read"))
    }

    @Test
    fun `notifications get no response`() {
        assertNull(handler.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
    }

    @Test
    fun `malformed input is rejected`() {
        fun code(body: String) = JsonParser.parseString(handler.handle(body)!!).asJsonObject.errorCode()
        assertEquals(-32700, code("{"))
        assertEquals(-32600, code("[]"))
        assertEquals(-32600, code("""{"id":1}"""))
    }
}
