package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult

/** Game options and key bindings. Implemented once per family of Minecraft versions. Client thread only. */
interface GameSettings {
    fun list(filter: String?): JsonObject
    fun get(name: String): JsonObject
    fun set(name: String, value: JsonElement): JsonObject
    fun keybinds(): JsonObject
    fun bind(action: String, keyName: String): JsonObject
}

private class SettingsTool(
    override val name: String,
    override val description: String,
    override val inputSchema: JsonObject,
    override val controlsGame: Boolean,
    private val run: (JsonObject) -> JsonObject,
) : Tool {
    override fun call(arguments: JsonObject) = ToolResult(run(arguments).toString())
}

private fun JsonObject.requireString(key: String) = string(key) ?: throw ToolException("'$key' is required")

fun settingsTools(settings: GameSettings, bridge: ClientBridge): List<Tool> = listOf(
    SettingsTool(
        "settings_list",
        "List the game's options (video, sound, controls, chat, accessibility...) with their current values.",
        schema { property("filter", "string", "Only settings whose name contains this text, for example 'distance' or 'soundVolume'.") },
        controlsGame = false,
    ) { args -> bridge.call { settings.list(args.string("filter")) } },
    SettingsTool(
        "settings_get",
        "Get one game option: its current value and which values it accepts.",
        schema(required = listOf("name")) { property("name", "string", "Setting name from settings_list, for example renderDistance.") },
        controlsGame = false,
    ) { args -> bridge.call { settings.get(args.requireString("name")) } },
    SettingsTool(
        "settings_set",
        "Change one game option. It applies immediately and is saved. Invalid values are rejected without changing anything. " +
            "Returns the previous value, so the change can be undone.",
        JsonObject().also { root ->
            schema(required = listOf("name", "value")) {
                property("name", "string", "Setting name from settings_list, for example renderDistance.")
                add("value", JsonObject().apply {
                    addProperty("description", "New value, in the same JSON type that settings_get returns: number, boolean or string.")
                })
            }.entrySet().forEach { (key, value) -> root.add(key, value) }
        },
        controlsGame = true,
    ) { args ->
        val name = args.requireString("name")
        val value = args.get("value") ?: throw ToolException("'value' is required")
        bridge.call { settings.set(name, value) }
    },
    SettingsTool(
        "keybinds_list",
        "List every key binding: the action id, the key bound to it and, if it was changed, the default key.",
        schema(),
        controlsGame = false,
    ) { bridge.call { settings.keybinds() } },
    SettingsTool(
        "keybinds_set",
        "Bind a game action to a key or mouse button. It applies immediately and is saved. The result says if other " +
            "actions use the same key.",
        schema(required = listOf("action", "key")) {
            property("action", "string", "Action id from keybinds_list, for example key.jump.")
            property("key", "string", "Key id such as key.keyboard.g or key.mouse.middle, or 'unbound', or 'default'.")
        },
        controlsGame = true,
    ) { args ->
        val action = args.requireString("action")
        val key = args.requireString("key")
        bridge.call { settings.bind(action, key) }
    },
)
