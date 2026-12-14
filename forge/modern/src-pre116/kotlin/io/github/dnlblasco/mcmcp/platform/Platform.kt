package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.compat.GuiGraphics
import java.nio.file.Path
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.ChatType
import net.minecraft.network.chat.Component
import net.minecraftforge.fml.client.registry.ClientRegistry
import net.minecraftforge.client.event.ClientChatReceivedEvent
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.TickEvent
import net.minecraftforge.eventbus.api.Event
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.fml.ModList
import net.minecraftforge.fml.loading.FMLPaths

/** Everything the mod needs from the mod loader, for Forge before 1.16. */
object Platform {
    internal lateinit var modBus: net.minecraftforge.eventbus.api.IEventBus

    private inline fun <reified T : Event> listen(noinline action: (T) -> Unit) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, T::class.java) { action(it) }
    }

    fun configDir(): Path = FMLPaths.CONFIGDIR.get()

    fun modVersion(): String = ModList.get().getModContainerById("mcmcp").get().modInfo.version.toString()

    fun onClientStarted(action: (Minecraft) -> Unit) {
        var done = false
        onTickStart {
            if (!done) {
                done = true
                action(it)
            }
        }
    }

    fun onClientStopping(action: () -> Unit) {
        // Forge has no event for this yet.
        Runtime.getRuntime().addShutdownHook(Thread { action() })
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.START) action(Minecraft.getInstance()) }
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.END) action(Minecraft.getInstance()) }
    }

    fun registerKey(mapping: KeyMapping): KeyMapping {
        ClientRegistry.registerKeyBinding(mapping)
        return mapping
    }

    fun boundKey(mapping: KeyMapping): InputConstants.Key = mapping.key

    /** Calls [action] every time a screen has built its widgets, with a way to add one more. */
    fun onScreenInit(action: (client: Minecraft, screen: Screen, addWidget: (AbstractWidget) -> Unit) -> Unit) {
        listen<GuiScreenEvent.InitGuiEvent.Post> { event -> action(Minecraft.getInstance(), event.gui) { event.addWidget(it) } }
    }

    /** Calls [onPress] when [mapping] is pressed while a screen is open, and keeps the press from the screen. */
    fun onScreenKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        listen<GuiScreenEvent.KeyboardKeyPressedEvent.Pre> { event ->
            if (mapping.matches(event.keyCode, event.scanCode)) {
                event.isCanceled = true
                onPress(Minecraft.getInstance())
            }
        }
    }

    fun onScreenDrawn(draw: (GuiGraphics) -> Unit) {
        listen<GuiScreenEvent.DrawScreenEvent.Post> { draw(GuiGraphics(com.mojang.blaze3d.vertex.PoseStack())) }
    }

    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        // Fired right before the chat is drawn, which happens in every frame of the HUD.
        listen<RenderGameOverlayEvent.Chat> { draw(GuiGraphics(com.mojang.blaze3d.vertex.PoseStack())) }
    }

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        listen<ClientChatReceivedEvent> { event ->
            val kind = when (event.type) {
                ChatType.CHAT -> "chat"
                ChatType.GAME_INFO -> "action_bar"
                else -> "system"
            }
            // Chat messages do not say who sent them before 1.16.
            val sender: String? = null
            listener(kind, sender, event.message.string)
        }
    }

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (Component) -> Boolean) {
        listen<ClientChatReceivedEvent> { event ->
            if (event.type == ChatType.SYSTEM && !allow(event.message)) event.isCanceled = true
        }
    }
}
