package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.tools.GameSettings
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.serialization.JsonOps
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.util.Optional
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.OptionInstance
import net.minecraft.sounds.SoundSource

/** Reads and changes the game options and key bindings. All methods must be called on the client thread. */
class SettingsController(private val client: Minecraft) : GameSettings {
    private val settings: Map<String, OptionInstance<*>> by lazy {
        val options = client.options
        val named = options.javaClass.methods
            .filter { it.parameterCount == 0 && it.returnType == OptionInstance::class.java }
            .associate { Names.method(it.name) to it.invoke(options) as OptionInstance<*> }
        //#if MC >= 11903
        val volumes = SoundSource.entries.associate {
            "soundVolume.${it.name.lowercase()}" to options.getSoundSourceOptionInstance(it)
        }
        //#else
        //$$ // The volume sliders are not options of their own before 1.19.3.
        //$$ val volumes = emptyMap<String, OptionInstance<*>>()
        //#endif
        (named + volumes).toSortedMap()
    }

    override fun list(filter: String?): JsonObject = JsonObject().apply {
        add("settings", JsonObject().apply {
            settings.filterKeys { filter == null || it.contains(filter, ignoreCase = true) }
                .forEach { (name, option) -> add(name, encode(option)) }
        })
    }

    override fun get(name: String): JsonObject {
        val option = find(name)
        return JsonObject().apply {
            addProperty("name", name)
            add("value", encode(option))
            addProperty("accepts", accepted(option))
            if (name in PLAYER_ONLY) addProperty("read_only", true)
        }
    }

    override fun set(name: String, value: JsonElement): JsonObject {
        val option = find(name)
        if (name in PLAYER_ONLY) throw ToolException("'$name' is a privacy choice that only the player can change, in the game's options.")
        @Suppress("UNCHECKED_CAST")
        val typed = option as OptionInstance<Any>
        val parsed = typed.codec().parse(JsonOps.INSTANCE, value)
        val candidate = parsed.result().orElse(null)
        // OptionInstance.set() silently resets invalid values to the default, so validate before calling it.
        val valid = candidate?.let { Compat.validate(typed, it) } ?: Optional.empty()
        if (!valid.isPresent) {
            val detail = parsed.error().map { " (${it.message()})" }.orElse("")
            throw ToolException("$value is not a valid value for '$name'$detail. It accepts ${accepted(option)}. Current value: ${encode(option)}.")
        }
        val previous = encode(option)
        typed.set(valid.get())
        client.options.save()
        return JsonObject().apply {
            addProperty("name", name)
            add("previous", previous)
            add("value", encode(option))
        }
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
            it.name.startsWith("key.mcmcp.") && key != InputConstants.UNKNOWN && KeyMappingHelper.getBoundKeyOf(it) == key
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

    private fun find(name: String): OptionInstance<*> = settings[name] ?: run {
        val similar = settings.keys.filter { it.contains(name, ignoreCase = true) || name.contains(it, ignoreCase = true) }
        val hint = if (similar.isEmpty()) "Call settings_list to see the available settings." else "Did you mean: ${similar.take(5).joinToString()}?"
        throw ToolException("There is no setting '$name'. $hint")
    }

    private fun encode(option: OptionInstance<*>): JsonElement {
        @Suppress("UNCHECKED_CAST")
        val typed = option as OptionInstance<Any>
        //#if MC >= 12005
        return typed.codec().encodeStart(JsonOps.INSTANCE, typed.get()).getOrThrow()
        //#else
        //$$ return typed.codec().encodeStart(JsonOps.INSTANCE, typed.get()).getOrThrow(false) {}
        //#endif
    }

    private fun accepted(option: OptionInstance<*>): String {
        val values = option.values()
        val current = option.get()
        return when {
            values is OptionInstance.IntRange -> "an integer from ${values.minInclusive()} to ${values.maxInclusive()}"
            current is Boolean -> "true or false"
            current is Enum<*> -> {
                @Suppress("UNCHECKED_CAST")
                val typed = option as OptionInstance<Any>
                current.declaringJavaClass.enumConstants.joinToString(prefix = "one of ") {
                    typed.codec().encodeStart(JsonOps.INSTANCE, it).result().map(Any::toString).orElse(it.name)
                }
            }
            current is Double -> "a number, usually from 0 to 1"
            current is Int -> "an integer"
            else -> "a value like ${encode(option)}"
        }
    }

    private companion object {
        val PLAYER_ONLY = setOf("telemetryOptInExtra", "sharePresence", "allowServerListing")
    }
}
