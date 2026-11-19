package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolResult

class StatusTool(
    private val bridge: ClientBridge,
    private val readStatus: () -> JsonObject,
) : Tool {
    override val name = "status"
    override val description =
        "Get the current state of the Minecraft client: whether it is in a menu, a singleplayer world or " +
            "a multiplayer server, the class name of the open screen (TitleScreen is the main menu, null means " +
            "no screen is open), the loading overlay if any, FPS and game version."
    override val inputSchema = JsonObject().apply {
        addProperty("type", "object")
        add("properties", JsonObject())
        addProperty("additionalProperties", false)
    }

    override fun call(arguments: JsonObject) = ToolResult(bridge.call(readStatus).toString())
}
