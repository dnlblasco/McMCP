package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolResult

/** A tool that reads something from the game on the client thread and returns it as JSON. */
class QueryTool(
    override val name: String,
    override val description: String,
    private val bridge: ClientBridge,
    override val inputSchema: JsonObject = schema(),
    private val query: (JsonObject) -> JsonObject,
) : Tool {
    override fun call(arguments: JsonObject) = ToolResult(bridge.call { query(arguments) }.toString())
}
