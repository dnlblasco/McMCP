package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.ChatEntry
import io.github.dnlblasco.mcmcp.tools.Frame
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.settings.KeyBinding
import net.minecraft.item.ItemStack
import net.minecraft.util.math.Vec3d
import net.minecraft.util.text.TextComponentString
import net.minecraft.client.util.InputMappings
import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import java.lang.reflect.Field
import java.util.concurrent.CompletableFuture

/** Small differences between the game's API and what the rest of the game layer wants to say. */
internal object Compat {
    fun screen(client: Minecraft): GuiScreen? = client.currentScreen

    fun setScreen(client: Minecraft, screen: GuiScreen?) = client.displayGuiScreen(screen)

    fun isIconified() = GLFW.glfwGetWindowAttrib(Minecraft.getInstance().mainWindow.handle, GLFW.GLFW_ICONIFIED) != 0

    fun gameMode(client: Minecraft): GameMode? = client.playerController?.currentGameType

    fun canUseCommands(client: Minecraft) = client.player?.commandSource?.hasPermissionLevel(2) == true

    fun eyes(client: Minecraft): Vec3d = client.player!!.getEyePosition(1f)

    fun execute(client: Minecraft, action: () -> Unit) {
        Platform.execute(Runnable(action))
    }

    fun id(stack: ItemStack): String = stack.item.registryName.toString()

    /** What is in the main framebuffer right now. Must be called on the client thread. */
    fun readFrame(client: Minecraft): Frame {
        val framebuffer = client.framebuffer
        val width = client.mainWindow.framebufferWidth
        val height = client.mainWindow.framebufferHeight
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1)
        var stride = width
        val raw: IntArray
        if (OpenGlHelper.isFramebufferEnabled()) {
            stride = framebuffer.framebufferTextureWidth
            val size = stride * framebuffer.framebufferTextureHeight
            val buffer = BufferUtils.createIntBuffer(size)
            GlStateManager.bindTexture(framebuffer.framebufferTexture)
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buffer)
            raw = IntArray(size).also { buffer.get(it) }
        } else {
            val buffer = BufferUtils.createIntBuffer(width * height)
            GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buffer)
            raw = IntArray(width * height).also { buffer.get(it) }
        }
        val pixels = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            pixels[y * width + x] = raw[(height - 1 - y) * stride + x] or 0xFF000000.toInt()
        }
        return Frame(width, height, pixels)
    }
}

/**
 * Private and protected members of the game. They have their readable name in development and their SRG name in the
 * game people play, so both are given.
 */
internal object Reflect {
    fun field(owner: Class<*>, vararg names: String): Field {
        for (name in names) {
            try {
                return owner.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
            }
        }
        throw NoSuchFieldException("${owner.name}: ${names.joinToString()}")
    }

    fun method(owner: Class<*>, names: List<String>, vararg parameters: Class<*>?): java.lang.reflect.Method {
        for (name in names) {
            try {
                return owner.getDeclaredMethod(name, *parameters).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
            }
        }
        throw NoSuchMethodException("${owner.name}: ${names.joinToString()}")
    }
}

/** Screens are reported under the names they have in current versions of the game, where there is an obvious one. */
internal object Names {
    private val known = mapOf(
        "GuiMainMenu" to "TitleScreen",
        "GuiIngameMenu" to "PauseScreen",
        "GuiDisconnected" to "DisconnectedScreen",
        "GuiConnecting" to "ConnectScreen",
        "GuiCreateWorld" to "CreateWorldScreen",
        "GuiWorldSelection" to "SelectWorldScreen",
        "GuiSelectWorld" to "SelectWorldScreen",
        "GuiOptions" to "OptionsScreen",
        "GuiChat" to "ChatScreen",
        "GuiInventory" to "InventoryScreen",
        "GuiContainerCreative" to "CreativeModeInventoryScreen",
        "GuiGameOver" to "DeathScreen",
        "GuiMultiplayer" to "JoinMultiplayerScreen",
        "GuiDownloadTerrain" to "LevelLoadingScreen",
        "GuiScreenWorking" to "ProgressScreen",
    )

    fun simple(type: Class<*>): String {
        val name = type.name.substringAfterLast('.').substringAfterLast('$')
        return known[name] ?: name
    }
}

/** Translates between key names, such as key.keyboard.e, and the game's own key objects. */
internal object Keys {
    fun code(name: String): InputMappings.Input? = try {
        InputMappings.getInputByName(name).takeIf { it != InputMappings.INPUT_INVALID }
    } catch (e: IllegalArgumentException) {
        null
    }

    fun name(input: InputMappings.Input): String = input.translationKey
}

/** Marks a screen that must only be operated by the person at the keyboard, never over MCP. */
interface PlayerOnlyScreen

// Chat functions must be called on the client thread.

private fun Minecraft.chattingPlayer() = player?.takeIf { world != null }
    ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

fun sendChatMessage(client: Minecraft, message: String) {
    client.chattingPlayer().sendChatMessage(message)
}

fun runCommand(client: Minecraft, command: String) {
    client.chattingPlayer().sendChatMessage("/$command")
}

/** Copies every chat and system message shown to the player into [buffer]. */
fun captureChat(buffer: RingBuffer<ChatEntry>) {
    Platform.onMessage { kind, text -> buffer.add(ChatEntry(kind, null, text)) }
}

/** Snapshot of the high level client state. Must be called on the client thread. */
fun readGameStatus(client: Minecraft): JsonObject = JsonObject().apply {
    val server = client.currentServerData
    addProperty(
        "state",
        when {
            client.world == null -> "menu"
            client.isIntegratedServerRunning -> "singleplayer"
            else -> "multiplayer"
        },
    )
    if (client.world != null && server != null) addProperty("server", server.serverIP)
    addProperty("screen", Compat.screen(client)?.let { Names.simple(it.javaClass) })
    disconnectReason(Compat.screen(client))?.let { addProperty("disconnect_reason", it) }
    addProperty("overlay", null as String?)
    addProperty("window_focused", client.isGameFocused)
    addProperty("control_enabled", ControlState.enabled)
    addProperty("fps", Minecraft.getDebugFPS())
    addProperty("version", "1.13.2")
}

/** Registers the key that lets the player take back control at any time, in game or in a menu. */
fun registerPanicKey(scheduler: TaskScheduler): KeyBinding {
    val mapping = Platform.registerKey(KeyBinding("key.mcmcp.panic", GLFW.GLFW_KEY_F10, "key.categories.misc"))

    fun trigger(client: Minecraft) {
        val enabled = ControlState.toggle()
        if (!enabled) {
            scheduler.cancel("Cancelled: the player pressed the panic key.")
            KeyBinding.unPressAllKeys()
        }
        val message = if (enabled) "McMCP control enabled" else "McMCP control disabled"

        client.ingameGUI.setOverlayMessage(TextComponentString(message), false)

    }

    Platform.onTickEnd { client ->
        while (mapping.isPressed) trigger(client)
    }
    // Key mappings are not processed while a screen is open.
    Platform.onScreenKey(mapping, ::trigger)
    return mapping
}

/**
 * Tells the player that the game is being controlled and how to stop it, and frees the mouse meanwhile so that
 * moving it does not interfere with whatever is being done.
 */
fun registerControlIndicator(panicKey: KeyBinding) {
    fun draw() {
        val client = Minecraft.getInstance()
        if (!ControlState.isActive || client.gameSettings.hideGUI) return
        val font = client.fontRenderer
        val title = "AI is controlling Minecraft"

        val keyName = panicKey.localizedName

        val hint = if (panicKey.isInvalid) "Bind \"McMCP: toggle remote control\" to be able to stop it" else "Press $keyName to stop"
        val width = maxOf(font.getStringWidth(title) + 10, font.getStringWidth(hint)) + 12
        Gui.drawRect(4, 4, 4 + width, 30, 0xB0000000.toInt())
        Gui.drawRect(4, 4, 6, 30, 0xFFFF5555.toInt())
        // Blinks once a second, like a recording light.
        if (System.currentTimeMillis() / 500 % 2 == 0L) Gui.drawRect(10, 10, 15, 15, 0xFFFF5555.toInt())
        font.drawStringWithShadow(title, 19f, 9f, 0xFFFFFFFF.toInt())
        font.drawStringWithShadow(hint, 10f, 20f, 0xFFAAAAAA.toInt())
    }

    Platform.onHud(::draw)
    // The HUD is not drawn in the main menu or behind most screens.
    Platform.onScreenDrawn(::draw)

    val clickCounter = Reflect.field(Minecraft::class.java, "leftClickCounter", "field_71429_W")
    val grabbed = Reflect.field(net.minecraft.client.MouseHelper::class.java, "mouseGrabbed", "field_198051_p")
    var released = false
    var pausePreference: Boolean? = null
    Platform.onTickStart { client ->
        val options = client.gameSettings
        if (ControlState.isControlling) {
            if (pausePreference == null) pausePreference = options.pauseOnLostFocus
            options.pauseOnLostFocus = false
        } else {
            pausePreference?.let {
                options.pauseOnLostFocus = it
                pausePreference = null
            }
        }
        if (ControlState.isHoldingAttack) {
            // A held attack only continues while the game believes it has the mouse.
            grabbed.setBoolean(client.mouseHelper, true)
            clickCounter.setInt(client, 0)
            released = true
        } else if (ControlState.isActive) {
            if (client.mouseHelper.isMouseGrabbed) {
                client.mouseHelper.ungrabMouse()
                grabbed.setBoolean(client.mouseHelper, false)
            }
            if (client.currentScreen == null) clickCounter.setInt(client, 0)
            released = true
        } else if (released) {
            released = false
            if (client.world != null && client.currentScreen == null) client.mouseHelper.grabMouse()
        }
    }
}

class ScreenCapture(private val client: Minecraft, private val bridge: io.github.dnlblasco.mcmcp.bridge.ClientBridge) {
    private class Delayed(var ticksLeft: Int, val action: () -> Unit)

    // Only touched on the client thread.
    private val delayed = mutableListOf<Delayed>()

    init {
        Platform.onTickEnd {
            val due = delayed.filter { --it.ticksLeft <= 0 }
            delayed.removeAll(due)
            due.forEach { it.action() }
        }
    }

    /** Captures the next available frame. Must not be called from the client thread. */
    fun capture(hideHud: Boolean): Frame = bridge.callAsync {
        if (Compat.isIconified()) {
            throw ToolException("The Minecraft window is minimized, so nothing is being rendered. Restore it and try again.")
        }
        val result = CompletableFuture<Frame>()
        val options = client.gameSettings
        if (hideHud && !options.hideGUI) {
            options.hideGUI = true
            // Give the game time to render a frame without the HUD.
            delayed += Delayed(3) {
                grab(result)
                options.hideGUI = false
            }
        } else {
            grab(result)
        }
        result
    }

    private fun grab(result: CompletableFuture<Frame>) {
        try {
            result.complete(Compat.readFrame(client))
        } catch (e: Throwable) {
            result.completeExceptionally(e)
        }
    }
}
