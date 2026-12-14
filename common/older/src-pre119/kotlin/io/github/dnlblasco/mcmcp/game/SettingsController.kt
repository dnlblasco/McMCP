package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.GameSettings
import java.io.File
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft

/**
 * Reads and changes the game options and key bindings. Before 1.19 the options are loose fields of different types,
 * so they are read and written in the form the game itself saves them in: the lines of options.txt.
 * All methods must be called on the client thread.
 */
class SettingsController(private val client: Minecraft) : GameSettings {
    private val file = File(client.gameDirectory, "options.txt")

    private fun read(): LinkedHashMap<String, String> {
        client.options.save()
        val values = LinkedHashMap<String, String>()
        file.readLines().forEach { line -> if (':' in line) values[line.substringBefore(':')] = line.substringAfter(':') }
        return values
    }

    private fun settings(): Map<String, String> =
        read().filterKeys { it != "version" && !it.startsWith("key_") }.toSortedMap()

    private fun encode(raw: String): JsonElement {
        val text = raw.removeSurrounding("\"")
        return when {
            text == "true" || text == "false" -> JsonPrimitive(text.toBoolean())
            text.toLongOrNull() != null -> JsonPrimitive(text.toLong())
            text.toDoubleOrNull() != null -> JsonPrimitive(text.toDouble())
            else -> JsonPrimitive(text)
        }
    }

    override fun list(filter: String?): JsonObject = JsonObject().apply {
        add("settings", JsonObject().apply {
            settings().filterKeys { filter == null || it.contains(filter, ignoreCase = true) }
                .forEach { (name, raw) -> add(name, encode(raw)) }
        })
    }

    private fun find(name: String): String {
        val settings = settings()
        return settings[name] ?: run {
            val similar = settings.keys.filter { it.contains(name, ignoreCase = true) || name.contains(it, ignoreCase = true) }
            val hint = if (similar.isEmpty()) "Call settings_list to see the available settings." else "Did you mean: ${similar.take(5).joinToString()}?"
            throw ToolException("There is no setting '$name'. $hint")
        }
    }

    override fun get(name: String): JsonObject {
        val raw = find(name)
        return JsonObject().apply {
            addProperty("name", name)
            add("value", encode(raw))
            addProperty("accepts", "a value like ${encode(raw)}")
            if (name in PLAYER_ONLY) addProperty("read_only", true)
        }
    }

    override fun set(name: String, value: JsonElement): JsonObject {
        val previous = find(name)
        if (name in PLAYER_ONLY) throw ToolException("'$name' is a privacy choice that only the player can change, in the game's options.")
        val text = if (value.isJsonPrimitive) value.asString else value.toString()
        if ('\n' in text || '\r' in text) throw ToolException("A setting value cannot contain line breaks.")
        val values = read()
        values[name] = if (previous.startsWith("\"")) "\"$text\"" else text
        write(values)
        val applied = read().getValue(name)
        return JsonObject().apply {
            addProperty("name", name)
            add("previous", encode(previous))
            add("value", encode(applied))
            if (encode(applied).asString != text) addProperty("note", "The game did not take the value as given and kept the one above.")
        }
    }

    private fun write(values: Map<String, String>) {
        file.writeText(values.entries.joinToString("\n", postfix = "\n") { "${it.key}:${it.value}" })
        client.options.load()
        client.options.save()
        client.levelRenderer.allChanged()
    }

    override fun keybinds(): JsonObject = JsonObject().apply {
        add("keybinds", JsonArray().apply {
            client.options.keyMappings.sortedBy { it.name }.forEach { add(describe(it)) }
        })
    }

    override fun bind(action: String, keyName: String): JsonObject {
        val mapping = client.options.keyMappings.find { it.name == action }
            ?: throw ToolException("Unknown action '$action'. Call keybinds_list to see them, for example key.jump.")
        if (action.startsWith("key.mcmcp.")) throw ToolException("'$action' is how the player controls this mod, so only they can rebind it.")
        val key = when (keyName) {
            "unbound" -> InputConstants.UNKNOWN
            "default" -> mapping.defaultKey
            else -> try {
                InputConstants.getKey(keyName)
            } catch (e: IllegalArgumentException) {
                throw ToolException("Unknown key '$keyName'. Examples: key.keyboard.g, key.keyboard.left.shift, key.mouse.middle. Or pass 'unbound' or 'default'.")
            }
        }
        val reserved = client.options.keyMappings.find {
            it.name.startsWith("key.mcmcp.") && key != InputConstants.UNKNOWN && Platform.boundKey(it) == key
        }
        if (reserved != null) throw ToolException("That key is reserved for '${reserved.name}'. Pick another one.")

        KeyMapping.releaseAll()
        mapping.setKey(key)
        KeyMapping.resetMapping()
        client.options.save()
        return describe(mapping).apply {
            val conflicts = client.options.keyMappings.filter { it !== mapping && !mapping.isUnbound && it.same(mapping) }
            if (conflicts.isNotEmpty()) add("also_bound_to", JsonArray().apply { conflicts.forEach { add(it.name) } })
        }
    }

    private fun describe(mapping: KeyMapping) = JsonObject().apply {
        addProperty("action", mapping.name)
        addProperty("key", mapping.saveString())
        if (!mapping.isDefault) addProperty("default", mapping.defaultKey.name)
    }

    private companion object {
        val PLAYER_ONLY = setOf("telemetryOptInExtra", "sharePresence", "allowServerListing")
    }
}
