package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import java.nio.file.Path
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModList
import net.neoforged.fml.loading.FMLPaths
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent
//#if MC >= 12005
import net.neoforged.neoforge.client.event.ClientTickEvent
//#else
//$$ import net.neoforged.neoforge.event.TickEvent
//#endif
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
//#if MC >= 260400
import net.neoforged.neoforge.client.event.RenderHudEvent
//#else
//$$ import net.neoforged.neoforge.client.event.RenderGuiEvent
//#endif
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.GameShuttingDownEvent

/** Everything the mod needs from the mod loader. Each loader has its own implementation of this object. */
object Platform {
    internal lateinit var modBus: IEventBus

    private val bus get() = NeoForge.EVENT_BUS

    private inline fun <reified T : net.neoforged.bus.api.Event> listen(noinline action: (T) -> Unit) {
        bus.addListener(EventPriority.NORMAL, false, T::class.java) { action(it) }
    }

    fun configDir(): Path = FMLPaths.CONFIGDIR.get()

    fun modVersion(): String = ModList.get().getModContainerById("mcmcp").get().modInfo.version.toString()

    fun onClientStarted(action: (Minecraft) -> Unit) {
        // The first tick: by then the game has finished constructing itself on every version.
        var done = false
        onTickStart {
            if (!done) {
                done = true
                action(it)
            }
        }
    }

    fun onClientStopping(action: () -> Unit) {
        listen<GameShuttingDownEvent> { action() }
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        //#if MC >= 12005
        listen<ClientTickEvent.Pre> { action(Minecraft.getInstance()) }
        //#else
        //$$ listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.START) action(Minecraft.getInstance()) }
        //#endif
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        //#if MC >= 12005
        listen<ClientTickEvent.Post> { action(Minecraft.getInstance()) }
        //#else
        //$$ listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.END) action(Minecraft.getInstance()) }
        //#endif
    }

    fun registerKey(mapping: KeyMapping): KeyMapping {
        modBus.addListener(EventPriority.NORMAL, false, RegisterKeyMappingsEvent::class.java) { it.register(mapping) }
        return mapping
    }

    fun boundKey(mapping: KeyMapping): InputConstants.Key = mapping.key

    /** Calls [action] every time a screen has built its widgets, with a way to add one more. */
    fun onScreenInit(action: (client: Minecraft, screen: Screen, addWidget: (AbstractWidget) -> Unit) -> Unit) {
        listen<ScreenEvent.Init.Post> { event ->
            action(Minecraft.getInstance(), event.screen) { event.addListener(it) }
        }
    }

    /** Calls [onPress] when [mapping] is pressed while a screen is open, and keeps the press from the screen. */
    fun onScreenKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        listen<ScreenEvent.KeyPressed.Pre> { event ->
            //#if MC >= 12109
            val pressed = mapping.matches(event.keyEvent)
            //#else
            //$$ val pressed = mapping.matches(event.keyCode, event.scanCode)
            //#endif
            if (pressed) {
                event.isCanceled = true
                onPress(Minecraft.getInstance())
            }
        }
    }

    fun onScreenDrawn(draw: (GuiGraphicsExtractor) -> Unit) {
        listen<ScreenEvent.Render.Post> { draw(it.guiGraphics) }
    }

    fun onHud(id: String, draw: (GuiGraphicsExtractor) -> Unit) {
        //#if MC >= 260400
        listen<RenderHudEvent.Post> { draw(it.guiGraphics) }
        //#else
        //$$ listen<RenderGuiEvent.Post> { draw(it.guiGraphics) }
        //#endif
    }

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        // Last, so that messages another listener hid or rewrote are recorded as the player sees them.
        bus.addListener(EventPriority.LOWEST, false, ClientChatReceivedEvent::class.java) { event ->
            val kind = when {
                event is ClientChatReceivedEvent.System && event.isOverlay -> "action_bar"
                event.isSystem -> "system"
                else -> "chat"
            }
            val sender = if (kind == "chat") Minecraft.getInstance().connection?.getPlayerInfo(event.sender)?.profile?.let(::nameOf) else null
            listener(kind, sender, event.message.string)
        }
    }

    private fun nameOf(profile: com.mojang.authlib.GameProfile): String? =
        //#if MC >= 12109
        profile.name()
        //#else
        //$$ profile.name
        //#endif

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (Component) -> Boolean) {
        listen<ClientChatReceivedEvent.System> { event ->
            if (!event.isOverlay && !allow(event.message)) event.isCanceled = true
        }
    }
}
