package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.Category
import io.github.dnlblasco.mcmcp.protocol.Permissions
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractSelectionList
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.gui.components.ObjectSelectionList
import net.minecraft.client.gui.components.events.ContainerEventHandler
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.layouts.LayoutElement
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput

/**
 * Reads and operates the open screen through the game's own GUI event handlers. Public methods block and must
 * not be called from the client thread.
 */
class ScreenController(
    private val client: Minecraft,
    private val bridge: ClientBridge,
    private val permissions: () -> Permissions,
) {
    // Ids belong to widget instances, so an id from an old screen can never hit a different widget.
    // Only touched on the client thread.
    private val ids = WeakHashMap<GuiEventListener, Int>()
    private var nextId = 1

    fun describe(): JsonObject = onClient { describeScreen() }

    fun click(widgetId: Int?, x: Double?, y: Double?, button: Int): JsonObject = act {
        val screen = requireScreen()
        val (px, py) = if (widgetId != null) {
            val element = findElement(screen, widgetId)
            if (element is AbstractWidget && !element.isActive) throw ToolException("Widget $widgetId is disabled.")
            center(element as LayoutElement)
        } else {
            x!! to y!!
        }
        if (px < 0 || py < 0 || px >= screen.width || py >= screen.height) {
            throw ToolException("The point ($px, $py) is outside the ${screen.width}x${screen.height} screen. If it is in a list, use screen_scroll first.")
        }
        Compat.clickAt(screen, px, py, button)
    }

    fun type(text: String, widgetId: Int?, replace: Boolean, submit: Boolean): JsonObject = act {
        val screen = requireScreen()
        val field = if (widgetId != null) {
            findElement(screen, widgetId)
        } else {
            //#if MC >= 11904
            elements(screen).firstOrNull { it.isFocused && (it is EditBox || it is MultiLineEditBox) }
            //#else
            //$$ elements(screen).firstOrNull { (it as? AbstractWidget)?.isFocused == true && (it is EditBox || it is MultiLineEditBox) }
            //#endif
                ?: throw ToolException("No text field is focused. Pass the widget_id of a text field from screen_get.")
        }
        if (field !is EditBox && field !is MultiLineEditBox) throw ToolException("Widget $widgetId is not a text field.")

        screen.setFocused(field)
        //#if MC >= 11904
        field.setFocused(true)
        //#else
        //$$ (field as? EditBox)?.setFocus(true)
        //#endif
        if (replace) {
            if (field is EditBox) field.value = "" else (field as MultiLineEditBox).setValue("")
        }
        text.codePoints().forEach { Compat.typeChar(field, it) }
        if (submit) Compat.pressEnter(screen)
    }

    fun scroll(amount: Double, x: Double?, y: Double?): JsonObject = act {
        val screen = requireScreen()
        //#if MC >= 12002
        screen.mouseScrolled(x ?: (screen.width / 2.0), y ?: (screen.height / 2.0), 0.0, amount)
        //#else
        //$$ screen.mouseScrolled(x ?: (screen.width / 2.0), y ?: (screen.height / 2.0), amount)
        //#endif
    }

    fun close(): JsonObject = act(guarded = false) { requireScreen().onClose() }

    fun slotClick(slot: Int, button: Int, mode: ContainerInput): JsonObject = act {
        val screen = requireScreen() as? AbstractContainerScreen<*>
            ?: throw ToolException("The open screen has no item slots. Open an inventory or a container first.")
        val menu = screen.menu
        if (slot != OUTSIDE && slot !in menu.slots.indices) {
            throw ToolException("Slot $slot does not exist. This screen has slots 0 to ${menu.slots.lastIndex}.")
        }
        val player = client.player ?: throw ToolException("No world is loaded.")
        client.gameMode!!.handleContainerInput(menu.containerId, slot, button, mode, player)
    }

    private fun act(guarded: Boolean = true, action: () -> Unit): JsonObject {
        // Buttons such as "Create New World" can keep the client thread busy for a long time.
        onClient {
            Compat.screen(client)?.let { screen ->
                if (screen is PlayerOnlyScreen) throw ToolException("This is the McMCP settings screen, which only the player can use.")
                if (guarded) checkPermissions(screen)
            }
            action()
        }
        // Let the game react, and the server answer, before describing the outcome.
        Thread.sleep(REACTION_MS)
        return describe()
    }

    /** Menus must not be a way around a permission that the player switched off. */
    private fun checkPermissions(screen: Screen) {
        val name = Names.of(screen.javaClass)
        val needed = when {
            screen is ChatScreen -> listOf(Category.CHAT, Category.COMMANDS)
            //#if MC >= 12100
            ".screens.options." in name || "WorldOptions" in name -> listOf(Category.SETTINGS)
            //#else
            //$$ screen is net.minecraft.client.gui.screens.OptionsScreen || screen is net.minecraft.client.gui.screens.OptionsSubScreen || "WorldOptions" in name -> listOf(Category.SETTINGS)
            //#endif
            ".screens.multiplayer." in name || ".screens.worldselection." in name -> listOf(Category.WORLDS)
            else -> return
        }
        val missing = needed.firstOrNull { !permissions().allows(it) } ?: return
        throw ToolException("The player has disabled the '${missing.id}' permission in the McMCP settings, so this screen cannot be operated. You can leave it with screen_close.")
    }

    private fun <T> onClient(block: () -> T): T =
        bridge.callAsync(TIMEOUT) { CompletableFuture.completedFuture(block()) }

    private fun requireScreen(): Screen = Compat.screen(client) ?: throw ToolException("No screen is open.")

    private fun elements(root: ContainerEventHandler): List<GuiEventListener> = root.children().flatMap { child ->
        val self = when {
            child is AbstractWidget && isVisible(child) -> listOf(child)
            root is AbstractSelectionList<*> && child is LayoutElement -> listOf(child)
            else -> emptyList()
        }
        self + if (child is ContainerEventHandler) elements(child) else emptyList()
    }

    private fun findElement(screen: Screen, id: Int): GuiEventListener =
        elements(screen).find { ids[it] == id }
            ?: throw ToolException("Widget $id no longer exists. Call screen_get to see the current widgets.")

    private fun isVisible(widget: AbstractWidget) = VISIBLE.getBoolean(widget)

    private fun center(element: LayoutElement) =
        (element.x + element.width / 2.0) to (element.y + element.height / 2.0)

    private fun describeScreen(): JsonObject = JsonObject().apply {
        val screen = Compat.screen(client)
        addProperty("screen", screen?.let { Names.simple(it.javaClass) })
        if (screen == null) return@apply
        if (screen is PlayerOnlyScreen) {
            addProperty("note", "These are the McMCP settings, which only the player can see and change.")
            return@apply
        }
        addProperty("title", screen.title.string)
        addProperty("width", screen.width)
        addProperty("height", screen.height)
        addProperty("gui_scale", client.window.guiScale)
        add("widgets", JsonArray().apply {
            elements(screen).filterNot(::isSlotWidget).forEach { element ->
                add(JsonObject().apply {
                    addProperty("id", ids.getOrPut(element) { nextId++ })
                    addProperty("type", Names.simple(element.javaClass).ifEmpty { Names.of(element.javaClass).substringAfterLast('.') })
                    val text = when (element) {
                        is AbstractWidget -> element.message.string
                        is ObjectSelectionList.Entry<*> -> element.narration.string
                        else -> ""
                    }
                    if (text.isNotEmpty()) addProperty("text", text)
                    when (element) {
                        is EditBox -> addProperty("value", element.value)
                        is MultiLineEditBox -> addProperty("value", element.value)
                    }
                    if (element is AbstractWidget && !element.isActive) addProperty("active", false)
                    element as LayoutElement
                    add("bounds", JsonArray().apply {
                        add(element.x)
                        add(element.y)
                        add(element.width)
                        add(element.height)
                    })
                })
            }
        })
        if (screen is AbstractContainerScreen<*>) add("container", describeContainer(screen))
    }

    /** Item slots are reported in the container section, so their widgets would only be noise. */
    private fun isSlotWidget(element: GuiEventListener) = Names.simple(element.javaClass).let { it == "SlotWidget" || it == "SlotGroup" }

    private fun describeContainer(screen: AbstractContainerScreen<*>) = JsonObject().apply {
        val menu = screen.menu
        if (!menu.carried.isEmpty) add("carried", describeStack(menu.carried))
        val empty = JsonObject()
        add("slots", JsonArray().apply {
            menu.slots.forEachIndexed { index, slot ->
                val owner = if (slot.container is Inventory) "player" else "container"
                if (slot.item.isEmpty) {
                    (empty.getAsJsonArray(owner) ?: JsonArray().also { empty.add(owner, it) }).add(index)
                } else {
                    add(describeStack(slot.item).apply {
                        addProperty("slot", index)
                        addProperty("owner", owner)
                    })
                }
            }
        })
        add("empty_slots", empty)
    }

    private companion object {
        const val OUTSIDE = -999
        const val REACTION_MS = 400L
        val TIMEOUT: Duration = Duration.ofSeconds(60)
        val VISIBLE = Names.field(AbstractWidget::class.java, "visible")
    }
}
