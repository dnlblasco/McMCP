package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.protocol.Category
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.GameSettings
import io.github.dnlblasco.mcmcp.transport.ServerConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.GuiTextField
import net.minecraft.client.settings.KeyBinding
import net.minecraft.client.util.InputMappings
import java.io.File

/**
 * Reads and changes the game options and key bindings, in the form the game itself saves them in: the lines of
 * options.txt. All methods must be called on the client thread.
 */
class SettingsController(private val client: Minecraft) : GameSettings {

    private val file = File(client.gameDir, "options.txt")

    private fun read(): LinkedHashMap<String, String> {
        client.gameSettings.saveOptions()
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
        file.writeText(values.entries.joinToString("\n", postfix = "\n") { "${it.key}:${it.value}" })
        client.gameSettings.loadOptions()
        client.gameSettings.saveOptions()
        client.worldRenderer.loadRenderers()
        val applied = read().getValue(name)
        return JsonObject().apply {
            addProperty("name", name)
            add("previous", encode(previous))
            add("value", encode(applied))
            if (encode(applied).asString != text) addProperty("note", "The game did not take the value as given and kept the one above.")
        }
    }

    override fun keybinds(): JsonObject = JsonObject().apply {
        add("keybinds", JsonArray().apply {
            client.gameSettings.keyBindings.sortedBy { it.keyDescription }.forEach { add(describe(it)) }
        })
    }

    override fun bind(action: String, keyName: String): JsonObject {
        val mappings = client.gameSettings.keyBindings
        val mapping = mappings.find { it.keyDescription == action }
            ?: throw ToolException("Unknown action '$action'. Call keybinds_list to see them, for example key.jump.")
        if (action.startsWith("key.mcmcp.")) throw ToolException("'$action' is how the player controls this mod, so only they can rebind it.")
        val key = when (keyName) {
            "unbound" -> InputMappings.INPUT_INVALID
            "default" -> mapping.default
            else -> Keys.code(keyName)
                ?: throw ToolException("Unknown key '$keyName'. Examples: key.keyboard.g, key.keyboard.left.shift, key.mouse.middle. Or pass 'unbound' or 'default'.")
        }
        val reserved = mappings.find { it.keyDescription.startsWith("key.mcmcp.") && key != InputMappings.INPUT_INVALID && it.key == key }
        if (reserved != null) throw ToolException("That key is reserved for '${reserved.keyDescription}'. Pick another one.")
        KeyBinding.unPressAllKeys()
        client.gameSettings.setKeyBindingCode(mapping, key)
        KeyBinding.resetKeyBindingArrayAndHash()
        client.gameSettings.saveOptions()
        return describe(mapping).apply {
            val conflicts = mappings.filter { it !== mapping && key != InputMappings.INPUT_INVALID && it.key == key }
            if (conflicts.isNotEmpty()) add("also_bound_to", JsonArray().apply { conflicts.forEach { add(it.keyDescription) } })
        }
    }

    private fun describe(mapping: KeyBinding) = JsonObject().apply {
        addProperty("action", mapping.keyDescription)
        addProperty("key", Keys.name(mapping.key))
        if (mapping.key != mapping.default) addProperty("default", Keys.name(mapping.default))
    }

    private companion object {
        val PLAYER_ONLY = setOf("snooperEnabled")
    }
}

/** Where the config screen reads the current config from and sends the edited one to. */
interface ConfigAccess {
    val current: ServerConfig

    /** Saves and applies [config]. Returns a message for the player if that was not possible. */
    fun apply(config: ServerConfig): String?
}

/** Adds the button that opens the McMCP settings to the game's options screen. */
fun registerConfigButton(access: () -> ConfigAccess?) {
    Platform.addOptionsButton("McMCP...") { client, screen ->
        access()?.let { Compat.setScreen(client, McMcpConfigScreen(screen, it)) }
    }
}

/** The values being edited. Nothing is applied until the player presses Done. */
private class Draft(config: ServerConfig) {
    var port = config.port.toString()
    var requireToken = config.requireToken
    var token = config.token
    val disabledCategories = config.disabledCategories.toMutableSet()
    val disabledTools = config.disabledTools.toMutableSet()
}

private val LABELS = listOf(
    Category.PLAY to "Move and play",
    Category.MENUS to "Use menus",
    Category.CHAT to "Chat",
    Category.COMMANDS to "Run commands",
    Category.WORLDS to "Join and leave worlds",
    Category.SETTINGS to "Change settings",
    Category.SCRIPTS to "Lua scripts",
    Category.BUILD to "Large builds",
)

private fun onOff(value: Boolean) = if (value) "ON" else "OFF"

/** A screen made of buttons that each run an action. */
abstract class ButtonScreen : GuiScreen(), PlayerOnlyScreen {
    protected abstract fun build()

    override fun initGui() {
        buttons.clear()
        children.clear()
        build()
    }

    protected fun rebuild() = initGui()

    protected fun button(text: String, x: Int, y: Int, width: Int = 150, height: Int = 20, action: () -> Unit) {
        addButton(object : GuiButton(buttons.size, x, y, width, height, text) {
            override fun onClick(mouseX: Double, mouseY: Double) = action()
        })
    }
}

class McMcpConfigScreen(private val parent: GuiScreen?, private val access: ConfigAccess) : ButtonScreen() {
    private val draft = Draft(access.current)
    private var message = ""
    private var port: GuiTextField? = null

    override fun build() {
        val left = width / 2 - 155
        val right = width / 2 + 5
        var y = 24
        port = GuiTextField(0, mc.fontRenderer, left, y, 150, 20).apply {
            maxStringLength = 5
            text = draft.port
        }
        button("Require token: ${onOff(draft.requireToken)}", right, y) {
            draft.requireToken = !draft.requireToken
            rebuild()
        }
        y += 24
        button("Copy token", left, y) {
            mc.keyboardListener.setClipboardString(draft.token)
            message = "Token copied to the clipboard"
        }
        button("Generate new token", right, y) {
            draft.token = ServerConfig.generateToken()
            message = "New token ready. Press Done to start using it"
        }
        y += 34
        LABELS.forEachIndexed { index, (category, text) ->
            button("$text: ${onOff(category.id !in draft.disabledCategories)}", if (index % 2 == 0) left else right, y + index / 2 * 22) {
                if (!draft.disabledCategories.remove(category.id)) draft.disabledCategories += category.id
                rebuild()
            }
        }
        y += 92
        button("Read-only", left, y, 98) {
            draft.disabledCategories += LABELS.map { it.first.id }
            rebuild()
        }
        button("Allow all", left + 106, y, 98) {
            draft.disabledCategories.clear()
            draft.disabledTools.clear()
            rebuild()
        }
        button("Tools...", left + 212, y, 98) { mc.displayGuiScreen(McMcpToolsScreen(this, draft.disabledTools)) }
        y += 24
        button("Done", left, y) { save() }
        button("Cancel", right, y) { mc.displayGuiScreen(parent) }
    }

    private fun save() {
        val number = draft.port.toIntOrNull()
        if (number == null || number !in 1..65535) {
            message = "The port must be a number from 1 to 65535"
            return
        }
        val error = access.apply(ServerConfig(number, draft.requireToken, draft.token, draft.disabledCategories.toSet(), draft.disabledTools.toSet()))
        if (error != null) message = error else mc.displayGuiScreen(parent)
    }

    override fun render(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        drawCenteredString(mc.fontRenderer, "McMCP settings", width / 2, 8, 0xFFFFFF)
        if (message.isNotEmpty()) drawCenteredString(mc.fontRenderer, message, width / 2, height - 14, 0xFFFF55)
        port?.drawTextField(mouseX, mouseY, partialTicks)
        super.render(mouseX, mouseY, partialTicks)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, mouseButton: Int): Boolean {
        port?.let { it.setFocused(it.mouseClicked(mouseX, mouseY, mouseButton)) }
        return super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    override fun charTyped(character: Char, modifiers: Int): Boolean = typed { it.charTyped(character, modifiers) }

    override fun keyPressed(key: Int, scanCode: Int, modifiers: Int): Boolean {
        if (key == 256) {
            close()
            return true
        }
        return typed { it.keyPressed(key, scanCode, modifiers) }
    }

    private fun typed(event: (GuiTextField) -> Boolean): Boolean {
        val field = port ?: return false
        return event(field).also { draft.port = field.text }
    }

    override fun close() {
        mc.displayGuiScreen(parent)
    }
}

private class McMcpToolsScreen(private val parent: GuiScreen, private val disabled: MutableSet<String>) : ButtonScreen() {
    override fun build() {
        val tools = Category.values().flatMap { it.tools }.filter { it != "release_all" }.sorted()
        val columns = 3
        val cell = ((width - 16) / columns).coerceAtMost(150)
        val left = (width - cell * columns) / 2
        val rows = (tools.size + columns - 1) / columns
        val rowHeight = ((height - 36) / rows).coerceAtMost(22)
        tools.forEachIndexed { index, tool ->
            button(if (tool in disabled) "§8$tool (off)" else tool, left + index % columns * cell, 6 + index / columns * rowHeight, cell - 2, rowHeight - 1) {
                if (!disabled.remove(tool)) disabled += tool
                rebuild()
            }
        }
        button("Back", width / 2 - 75, height - 24) { mc.displayGuiScreen(parent) }
    }

    override fun render(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        super.render(mouseX, mouseY, partialTicks)
    }

    override fun close() {
        mc.displayGuiScreen(parent)
    }
}
