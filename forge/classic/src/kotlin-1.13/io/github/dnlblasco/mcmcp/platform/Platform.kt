package io.github.dnlblasco.mcmcp.platform

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiOptions
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.settings.KeyBinding

import net.minecraft.util.text.ChatType

import net.minecraft.util.text.ITextComponent
import net.minecraftforge.client.event.ClientChatReceivedEvent
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.client.registry.ClientRegistry
import net.minecraftforge.fml.ModList
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import java.io.File
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

/** Everything the mod needs from the mod loader. Each loader has its own implementation of this object. */
object Platform {
    private val tasks = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    private val started = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val tickStart = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val tickEnd = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val hud = CopyOnWriteArrayList<() -> Unit>()
    private val screenDrawn = CopyOnWriteArrayList<() -> Unit>()
    private val screenKeys = CopyOnWriteArrayList<Pair<KeyBinding, (Minecraft) -> Unit>>()
    private val optionsButtons = CopyOnWriteArrayList<Pair<String, (Minecraft, GuiScreen) -> Unit>>()
    private val messages = CopyOnWriteArrayList<(String, String) -> Unit>()
    private val filters = CopyOnWriteArrayList<(ITextComponent) -> Boolean>()

    init {

        MinecraftForge.EVENT_BUS.register(Listener())

    }

    fun configDir(): Path = File(Minecraft.getInstance().gameDir, "config").toPath()

    /**
     * Runs [task] on the client thread, at the start of the next tick. The game's own task queue is not used because
     * it stays locked while its tasks run, and opening or leaving a world waits for threads that add to it.
     */
    fun execute(task: Runnable) {
        tasks.add(task)
    }

    fun modVersion(): String = ModList.get().getModContainerById("mcmcp").map { it.modInfo.version.toString() }.orElse("unknown")

    fun onClientStarted(action: (Minecraft) -> Unit) {
        started += action
    }

    fun onClientStopping(action: () -> Unit) {
        Runtime.getRuntime().addShutdownHook(Thread(action))
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        tickStart += action
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        tickEnd += action
    }

    fun registerKey(mapping: KeyBinding): KeyBinding = mapping.also { ClientRegistry.registerKeyBinding(it) }

    /** Adds a button called [label] to the game's options screen. */
    fun addOptionsButton(label: String, onPress: (Minecraft, GuiScreen) -> Unit) {
        optionsButtons += label to onPress
    }

    /** Calls [onPress] when [mapping] is pressed while a screen is open, and keeps the press from the screen. */
    fun onScreenKey(mapping: KeyBinding, onPress: (Minecraft) -> Unit) {
        screenKeys += mapping to onPress
    }

    fun onScreenDrawn(draw: () -> Unit) {
        screenDrawn += draw
    }

    fun onHud(draw: () -> Unit) {
        hud += draw
    }

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, text: String) -> Unit) {
        messages += listener
    }

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (ITextComponent) -> Boolean) {
        filters += allow
    }

    /** Public, with public methods, as Forge's event bus requires. */
    class Listener {
        private var running = false

        @SubscribeEvent
        fun tick(event: TickEvent.ClientTickEvent) {
            val client = Minecraft.getInstance()
            if (event.phase == TickEvent.Phase.START) {
                if (!running) {
                    running = true
                    started.forEach { it(client) }
                }
                // Only what is already waiting: a task may add another one for the next tick.
                repeat(tasks.size) { tasks.poll()?.run() }
                tickStart.forEach { it(client) }
            } else {
                tickEnd.forEach { it(client) }
            }
        }

        @SubscribeEvent
        fun overlay(event: RenderGameOverlayEvent.Post) {
            if (event.type == RenderGameOverlayEvent.ElementType.ALL) hud.forEach { it() }
        }

        @SubscribeEvent
        fun drawn(@Suppress("UNUSED_PARAMETER") event: GuiScreenEvent.DrawScreenEvent.Post) {
            screenDrawn.forEach { it() }
        }

        @SubscribeEvent
        fun initialized(event: GuiScreenEvent.InitGuiEvent.Post) {
            val screen = event.gui
            if (screen !is GuiOptions) return
            optionsButtons.forEach { (label, onPress) ->
                event.addButton(object : GuiButton(0x4D43, screen.width - 84, 6, 78, 20, label) {
                    override fun onClick(mouseX: Double, mouseY: Double) = onPress(Minecraft.getInstance(), screen)
                })
            }
        }

        @SubscribeEvent
        fun key(event: GuiScreenEvent.KeyboardKeyPressedEvent.Pre) {
            val match = screenKeys.firstOrNull { !it.first.isInvalid && it.first.matchesKey(event.keyCode, event.scanCode) } ?: return
            event.isCanceled = true
            match.second(Minecraft.getInstance())
        }

        @SubscribeEvent
        fun chat(event: ClientChatReceivedEvent) {

            val kind = when (event.type) {
                ChatType.CHAT -> "chat"
                ChatType.GAME_INFO -> "action_bar"
                else -> "system"
            }

            if (kind != "chat" && !filters.all { it(event.message) }) {
                event.isCanceled = true
                return
            }
            messages.forEach { it(kind, event.message.string) }
        }
    }
}
