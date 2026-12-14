package io.github.dnlblasco.mcmcp.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Base64

/** Handles MCP JSON-RPC messages, independently of the transport that carries them. */
class McpHandler(
    private val serverVersion: String,
    tools: List<Tool>,
    private val onToolFailure: (String, Throwable) -> Unit = { _, _ -> },
    /** Called before running a tool that controls the game. Throws [ToolException] to refuse the call. */
    private val beforeControl: () -> Unit = {},
    /** Called when a tool that controls the game has ended, if [beforeControl] let it start. */
    private val afterControl: () -> Unit = {},
    /** Why the named tool is switched off right now, or null if it can be called. */
    private val denial: (String) -> String? = { null },
) {
    private val tools = tools.associateBy { it.name }

    /** Returns the serialized response, or null if the message does not expect one. */
    fun handle(body: String): String? {
        val message = try {
            JsonParser().parse(body)
        } catch (e: Exception) {
            return error(JsonNull.INSTANCE, PARSE_ERROR, "Parse error")
        }
        if (message !is JsonObject || message.string("jsonrpc") != "2.0") {
            return error(JsonNull.INSTANCE, INVALID_REQUEST, "Invalid request")
        }

        val id = message.get("id")
        val method = message.string("method")
        if (method == null) {
            // Responses from the client need no reply.
            if (message.has("result") || message.has("error")) return null
            return error(id ?: JsonNull.INSTANCE, INVALID_REQUEST, "Missing method")
        }
        // Notifications have no id and must not be answered.
        if (id == null) return null

        val params = message.get("params") as? JsonObject ?: JsonObject()
        return when (method) {
            "initialize" -> result(id, initialize(params))
            "ping" -> result(id, JsonObject())
            "tools/list" -> result(id, listTools())
            "tools/call" -> callTool(id, params)
            else -> error(id, METHOD_NOT_FOUND, "Method not found: $method")
        }
    }

    private fun initialize(params: JsonObject) = JsonObject().apply {
        val requested = params.string("protocolVersion")
        addProperty("protocolVersion", requested?.takeIf { it in SUPPORTED_VERSIONS } ?: SUPPORTED_VERSIONS.first())
        add("capabilities", JsonObject().apply { add("tools", JsonObject()) })
        add("serverInfo", JsonObject().apply {
            addProperty("name", "mcmcp")
            addProperty("version", serverVersion)
        })
    }

    private fun listTools() = JsonObject().apply {
        add("tools", JsonArray().also { array ->
            tools.values.filter { denial(it.name) == null }.forEach { tool ->
                array.add(JsonObject().apply {
                    addProperty("name", tool.name)
                    addProperty("description", tool.description)
                    add("inputSchema", tool.inputSchema)
                })
            }
        })
    }

    private fun callTool(id: JsonElement, params: JsonObject): String {
        val name = params.string("name") ?: return error(id, INVALID_PARAMS, "Missing tool name")
        val tool = tools[name] ?: return error(id, INVALID_PARAMS, "Unknown tool: $name")
        val arguments = when (val raw = params.get("arguments")) {
            null -> JsonObject()
            is JsonObject -> raw
            else -> return error(id, INVALID_PARAMS, "Tool arguments must be an object")
        }
        val outcome = run(tool, arguments)
        return result(id, JsonObject().apply {
            add("content", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", "text")
                    addProperty("text", outcome.text)
                })
                outcome.images.forEach { image ->
                    add(JsonObject().apply {
                        addProperty("type", "image")
                        addProperty("data", Base64.getEncoder().encodeToString(image.bytes))
                        addProperty("mimeType", image.mimeType)
                    })
                }
            })
            addProperty("isError", outcome.isError)
        })
    }

    /** Calls a tool from inside the mod, with the same checks as a call from a client. */
    fun call(name: String, arguments: JsonObject): ToolResult {
        val tool = tools[name] ?: return ToolResult("There is no tool called '$name'.", isError = true)
        return run(tool, arguments)
    }

    private fun run(tool: Tool, arguments: JsonObject): ToolResult = try {
        denial(tool.name)?.let { throw ToolException(it) }
        if (tool.controlsGame) beforeControl()
        try {
            checkArgumentNames(tool, arguments)
            tool.call(arguments)
        } finally {
            if (tool.controlsGame) afterControl()
        }
    } catch (e: ToolException) {
        ToolResult(e.message.orEmpty(), isError = true)
    } catch (e: Exception) {
        onToolFailure(tool.name, e)
        ToolResult("Internal error in ${tool.name} (${e.javaClass.simpleName}). Check the game log.", isError = true)
    }

    /** A misspelled argument would otherwise be ignored and the call would quietly do something else. */
    private fun checkArgumentNames(tool: Tool, arguments: JsonObject) {
        val known = (tool.inputSchema.get("properties") as? JsonObject)?.entrySet()?.map { it.key } ?: return
        val unknown = arguments.entrySet().map { it.key } - known.toSet()
        if (unknown.isEmpty()) return
        val valid = if (known.isEmpty()) "It takes no arguments." else "Valid arguments: ${known.joinToString()}."
        throw ToolException("${tool.name} has no argument ${unknown.joinToString { "'$it'" }}. $valid")
    }

    private fun result(id: JsonElement, result: JsonObject) = envelope(id).apply { add("result", result) }.toString()

    private fun error(id: JsonElement, code: Int, text: String) = envelope(id).apply {
        add("error", JsonObject().apply {
            addProperty("code", code)
            addProperty("message", text)
        })
    }.toString()

    private fun envelope(id: JsonElement) = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        add("id", id)
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    companion object {
        val SUPPORTED_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")

        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
    }
}
