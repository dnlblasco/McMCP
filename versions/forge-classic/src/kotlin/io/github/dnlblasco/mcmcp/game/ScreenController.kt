package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.Category
import io.github.dnlblasco.mcmcp.protocol.Permissions
import io.github.dnlblasco.mcmcp.protocol.ToolException
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiChat
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.GuiSlot
import net.minecraft.client.gui.GuiTextField
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.entity.player.InventoryPlayer
import net.minecraft.inventory.ClickType
import java.time.Duration
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture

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
    private val ids = WeakHashMap<Any, Int>()
    private var nextId = 1

    private val buttonList = Reflect.field(GuiScreen::class.java, "buttonList", "field_146292_n")
    private val mouseClicked = Reflect.method(GuiScreen::class.java, listOf("mouseClicked", "func_73864_a"), Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    private val mouseReleased = Reflect.method(GuiScreen::class.java, listOf("mouseReleased", "func_146286_b"), Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    private val keyTyped = Reflect.method(GuiScreen::class.java, listOf("keyTyped", "func_73869_a"), Char::class.javaPrimitiveType, Int::class.javaPrimitiveType)

    fun describe(): JsonObject = onClient { describeScreen() }

    fun click(widgetId: Int?, x: Double?, y: Double?, button: Int): JsonObject = act {
        val screen = requireScreen()
        val (px, py) = if (widgetId != null) {
            when (val element = findElement(screen, widgetId)) {
                is GuiButton -> {
                    if (!element.enabled) throw ToolException("Widget $widgetId is disabled.")
//#if MC >= 11100
                    (element.x + element.width / 2) to (element.y + element.height / 2)
//#else
//$$                     (element.xPosition + element.width / 2) to (element.yPosition + element.height / 2)
//#endif
                }
//#if MC >= 11100
                else -> (element as GuiTextField).let { (it.x + it.width / 2) to (it.y + it.height / 2) }
//#else
//$$                 else -> (element as GuiTextField).let { (it.xPosition + it.width / 2) to (it.yPosition + it.height / 2) }
//#endif
            }
        } else {
            x!!.toInt() to y!!.toInt()
        }
        if (px < 0 || py < 0 || px >= screen.width || py >= screen.height) {
            throw ToolException("The point ($px, $py) is outside the ${screen.width}x${screen.height} screen. If it is in a list, use screen_scroll first.")
        }
        // Screens have their own mouse handlers, which the game calls through these.
        invoke { mouseClicked.invoke(screen, px, py, button) }
        if (Compat.screen(client) === screen) invoke { mouseReleased.invoke(screen, px, py, button) }
    }

    fun type(text: String, widgetId: Int?, replace: Boolean, submit: Boolean): JsonObject = act {
        val screen = requireScreen()
        val field = if (widgetId != null) {
            findElement(screen, widgetId) as? GuiTextField ?: throw ToolException("Widget $widgetId is not a text field.")
        } else {
            textFields(screen).firstOrNull { it.isFocused }
                ?: throw ToolException("No text field is focused. Pass the widget_id of a text field from screen_get.")
        }
        textFields(screen).forEach { it.isFocused = it === field }
        if (replace) field.text = ""
        text.forEach { character -> invoke { keyTyped.invoke(screen, character, 0) } }
        if (submit) invoke { keyTyped.invoke(screen, '\r', 28) }
    }

    fun scroll(amount: Double, @Suppress("UNUSED_PARAMETER") x: Double?, @Suppress("UNUSED_PARAMETER") y: Double?): JsonObject = act {
        val screen = requireScreen()
        fieldValues(screen).filterIsInstance<GuiSlot>().forEach { it.scrollBy((-amount * it.slotHeight / 2).toInt()) }
    }

    fun close(): JsonObject = act(guarded = false) {
        val screen = requireScreen()
        invoke { keyTyped.invoke(screen, 27.toChar(), 1) }
    }

    fun slotClick(slot: Int, button: Int, mode: ClickType): JsonObject = act {
        val screen = requireScreen() as? GuiContainer
            ?: throw ToolException("The open screen has no item slots. Open an inventory or a container first.")
        val menu = screen.inventorySlots
        if (slot != OUTSIDE && slot !in 0 until menu.inventorySlots.size) {
            throw ToolException("Slot $slot does not exist. This screen has slots 0 to ${menu.inventorySlots.size - 1}.")
        }
        val player = client.player ?: throw ToolException("No world is loaded.")
//#if MC >= 10900
        client.playerController!!.windowClick(menu.windowId, slot, button, mode, player)
//#else
//$$         client.playerController!!.windowClick(menu.windowId, slot, button, mode.ordinal, player)
//#endif
    }

    private fun invoke(call: () -> Unit) {
        try {
            call()
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.cause ?: e
        }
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
    private fun checkPermissions(screen: GuiScreen) {
        val name = screen.javaClass.name.substringAfterLast('.').substringBefore('$')
        val needed = when {
            screen is GuiChat -> listOf(Category.CHAT, Category.COMMANDS)
            name in SETTINGS_SCREENS -> listOf(Category.SETTINGS)
            name in WORLD_SCREENS -> listOf(Category.WORLDS)
            else -> return
        }
        val missing = needed.firstOrNull { !permissions().allows(it) } ?: return
        throw ToolException("The player has disabled the '${missing.id}' permission in the McMCP settings, so this screen cannot be operated. You can leave it with screen_close.")
    }

    private fun <T> onClient(block: () -> T): T =
        bridge.callAsync(TIMEOUT) { CompletableFuture.completedFuture(block()) }

    private fun requireScreen(): GuiScreen = Compat.screen(client) ?: throw ToolException("No screen is open.")

    private fun fieldValues(screen: GuiScreen): List<Any> {
        val values = ArrayList<Any>()
        var type: Class<*>? = screen.javaClass
        while (type != null && type != GuiScreen::class.java) {
            for (field in type.declaredFields) {
                if (field.type.isPrimitive || java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                field.get(screen)?.let { values += it }
            }
            type = type.superclass
        }
        return values
    }

    private fun textFields(screen: GuiScreen) = fieldValues(screen).filterIsInstance<GuiTextField>()

    @Suppress("UNCHECKED_CAST")
    private fun elements(screen: GuiScreen): List<Any> =
        (buttonList.get(screen) as List<GuiButton>).filter { it.visible } + textFields(screen).filter { it.visible }

    private fun findElement(screen: GuiScreen, id: Int): Any =
        elements(screen).find { ids[it] == id }
            ?: throw ToolException("Widget $id no longer exists. Call screen_get to see the current widgets.")

    private fun describeScreen(): JsonObject = JsonObject().apply {
        val screen = Compat.screen(client)
        addProperty("screen", screen?.let { Names.simple(it.javaClass) })
        if (screen == null) return@apply
        if (screen is PlayerOnlyScreen) {
            addProperty("note", "These are the McMCP settings, which only the player can see and change.")
            return@apply
        }
        addProperty("width", screen.width)
        addProperty("height", screen.height)
//#if MC >= 10808
        addProperty("gui_scale", ScaledResolution(client).scaleFactor)
//#else
//$$         addProperty("gui_scale", ScaledResolution(client, client.displayWidth, client.displayHeight).scaleFactor)
//#endif
        add("widgets", JsonArray().apply {
            elements(screen).forEach { element ->
                add(JsonObject().apply {
                    addProperty("id", ids.getOrPut(element) { nextId++ })
                    addProperty("type", Names.simple(element.javaClass))
                    val bounds = JsonArray()
                    if (element is GuiButton) {
                        if (element.displayString.isNotEmpty()) addProperty("text", element.displayString)
                        if (!element.enabled) addProperty("active", false)
                        bounds(element).forEach { bounds.add(it) }
                    } else {
                        element as GuiTextField
                        addProperty("value", element.text)
                        bounds(element).forEach { bounds.add(it) }
                    }
                    add("bounds", bounds)
                })
            }
        })
        if (screen is GuiContainer) add("container", describeContainer(screen))
    }

//#if MC >= 11100
    private fun bounds(element: Any): List<Int> = when (element) {
        is GuiButton -> listOf(element.x, element.y, element.width, element.height)
        else -> (element as GuiTextField).let { listOf(it.x, it.y, it.width, it.height) }
    }
//#else
//$$     private fun bounds(element: Any): List<Int> = when (element) {
//$$         is GuiButton -> listOf(element.xPosition, element.yPosition, element.width, element.height)
//$$         else -> (element as GuiTextField).let { listOf(it.xPosition, it.yPosition, it.width, it.height) }
//$$     }
//#endif

    private fun describeContainer(screen: GuiContainer) = JsonObject().apply {
        val carried = client.player!!.inventory.itemStack
        if (!carried.isEmpty) add("carried", describeStack(carried))
        val empty = JsonObject()
        add("slots", JsonArray().apply {
            @Suppress("UNCHECKED_CAST")
            (screen.inventorySlots.inventorySlots as List<net.minecraft.inventory.Slot>).forEachIndexed { index, slot ->
                val owner = if (slot.inventory is InventoryPlayer) "player" else "container"
                if (!slot.hasStack) {
                    (empty.getAsJsonArray(owner) ?: JsonArray().also { empty.add(owner, it) }).add(index)
                } else {
                    add(describeStack(slot.stack).apply {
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
        val SETTINGS_SCREENS = setOf(
            "GuiOptions", "GuiVideoSettings", "GuiControls", "ScreenChatOptions", "GuiLanguage", "GuiCustomizeSkin",
            "GuiScreenOptionsSounds", "GuiShareToLan", "GuiScreenResourcePacks", "GuiSnooper",
        )
        val WORLD_SCREENS = setOf(
            "GuiMultiplayer", "GuiWorldSelection", "GuiSelectWorld", "GuiCreateWorld", "GuiScreenAddServer",
            "GuiScreenServerList", "GuiWorldEdit",
        )
    }
}
