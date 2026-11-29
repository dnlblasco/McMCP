package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.protocol.Category
import io.github.dnlblasco.mcmcp.transport.ServerConfig
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.network.chat.Component

/** Where the config screen reads the current config from and sends the edited one to. */
interface ConfigAccess {
    val current: ServerConfig

    /** Saves and applies [config]. Returns a message for the player if that was not possible. */
    fun apply(config: ServerConfig): String?
}

/** Adds the button that opens the McMCP settings to the game's options screen. */
fun registerConfigButton(access: () -> ConfigAccess?) {
    ScreenEvents.AFTER_INIT.register { client, screen, width, _ ->
        val config = access()
        if (screen is OptionsScreen && config != null) {
            Screens.getWidgets(screen).add(
                Button.builder(Component.literal("McMCP...")) { Compat.setScreen(client, McMcpConfigScreen(client, screen, config)) }
                    .bounds(width - 84, 6, 78, 20)
                    .build(),
            )
        }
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

private val LABELS = mapOf(
    Category.PLAY to "Move and play",
    Category.MENUS to "Use menus",
    Category.CHAT to "Chat",
    Category.COMMANDS to "Run commands",
    Category.WORLDS to "Join and leave worlds",
    Category.SETTINGS to "Change settings",
    Category.SCRIPTS to "Lua scripts",
    Category.BUILD to "Large builds",
)

class McMcpConfigScreen(
    private val client: Minecraft,
    private val parent: Screen?,
    private val access: ConfigAccess,
) : Screen(Component.literal("McMCP settings")), PlayerOnlyScreen {
    private val draft = Draft(access.current)
    private var message = ""

    override fun init() {
        val left = width / 2 - 155
        val right = width / 2 + 5
        var y = 8
        fun label(text: String, top: Int) {
            val component = Component.literal(text)
            val textWidth = font.width(component)
            addRenderableWidget(StringWidget((width - textWidth) / 2, top, textWidth, 10, component, font))
        }
        fun button(text: String, x: Int, top: Int, buttonWidth: Int = 150, action: () -> Unit) =
            addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, top, buttonWidth, 20).build())

        label("McMCP settings", y)
        y += 16
        val port = EditBox(font, left, y, 150, 20, Component.literal("Port"))
        port.setMaxLength(5)
        port.value = draft.port
        port.setResponder { draft.port = it }
        addRenderableWidget(port)
        addRenderableWidget(
            CycleButton.onOffBuilder(draft.requireToken)
                .create(right, y, 150, 20, Component.literal("Require token")) { _, value -> draft.requireToken = value },
        )
        y += 24
        button("Copy token", left, y) {
            client.keyboardHandler.setClipboard(draft.token)
            show("Token copied to the clipboard")
        }
        button("Generate new token", right, y) {
            draft.token = ServerConfig.generateToken()
            show("New token ready. Press Done to start using it")
        }

        y += 30
        label("What the AI is allowed to do", y)
        y += 14
        LABELS.entries.forEachIndexed { index, (category, text) ->
            addRenderableWidget(
                CycleButton.onOffBuilder(category.id !in draft.disabledCategories)
                    .create(if (index % 2 == 0) left else right, y + index / 2 * 22, 150, 20, Component.literal(text)) { _, allowed ->
                        if (allowed) draft.disabledCategories -= category.id else draft.disabledCategories += category.id
                    },
            )
        }
        y += 92
        button("Read-only", left, y, 98) {
            draft.disabledCategories += LABELS.keys.map { it.id }
            rebuildWidgets()
        }
        button("Allow all", left + 106, y, 98) {
            draft.disabledCategories.clear()
            draft.disabledTools.clear()
            rebuildWidgets()
        }
        button("Tools...", left + 212, y, 98) { Compat.setScreen(client, McMcpToolsScreen(client, this, draft.disabledTools)) }

        y += 24
        button("Done", left, y) { save() }
        button("Cancel", right, y) { onClose() }
        if (message.isNotEmpty()) label(message, y + 24)
    }

    private fun show(text: String) {
        message = text
        rebuildWidgets()
    }

    private fun save() {
        val port = draft.port.toIntOrNull()
        if (port == null || port !in 1..65535) return show("The port must be a number from 1 to 65535")
        val error = access.apply(ServerConfig(port, draft.requireToken, draft.token, draft.disabledCategories.toSet(), draft.disabledTools.toSet()))
        if (error != null) show(error) else onClose()
    }

    override fun onClose() = Compat.setScreen(client, parent)
}

private class McMcpToolsScreen(
    private val client: Minecraft,
    private val parent: Screen,
    private val disabled: MutableSet<String>,
) : Screen(Component.literal("McMCP tools")), PlayerOnlyScreen {
    override fun init() {
        val tools = Category.entries.flatMap { it.tools }.filter { it != "release_all" }.sorted()
        val columns = 3
        val cell = ((width - 16) / columns).coerceAtMost(150)
        val left = (width - cell * columns) / 2
        val rows = (tools.size + columns - 1) / columns
        val rowHeight = ((height - 36) / rows).coerceAtMost(22)
        tools.forEachIndexed { index, tool ->
            addRenderableWidget(
                //#if MC >= 12111
                CycleButton.booleanBuilder(Component.literal(tool), Component.literal("§8$tool (off)"), tool !in disabled)
                //#else
                //$$ CycleButton.booleanBuilder(Component.literal(tool), Component.literal("§8$tool (off)")).withInitialValue(tool !in disabled)
                //#endif
                    .displayOnlyValue()
                    .create(left + index % columns * cell, 6 + index / columns * rowHeight, cell - 2, rowHeight - 1, Component.literal(tool)) { _, enabled ->
                        if (enabled) disabled -= tool else disabled += tool
                    },
            )
        }
        addRenderableWidget(
            Button.builder(Component.literal("Back")) { onClose() }.bounds(width / 2 - 75, height - 24, 150, 20).build(),
        )
    }

    override fun onClose() = Compat.setScreen(client, parent)
}
