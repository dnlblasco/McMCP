package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import java.nio.file.Path
import java.util.function.Consumer
import java.util.function.Predicate
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraftforge.client.event.ClientChatReceivedEvent
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent
import net.minecraftforge.client.event.RegisterKeyMappingsEvent
import net.minecraftforge.client.event.ScreenEvent
//#if MC >= 12106
import net.minecraftforge.client.event.SystemMessageReceivedEvent
//#endif
import net.minecraftforge.event.GameShuttingDownEvent
import net.minecraftforge.event.TickEvent
import net.minecraftforge.fml.ModList
import net.minecraftforge.fml.loading.FMLPaths

/** Everything the mod needs from the mod loader. Each loader has its own implementation of this object. */
object Platform {
    fun configDir(): Path = FMLPaths.CONFIGDIR.get()

    fun modVersion(): String {
        //#if MC >= 260100
        val container = ModList.getModContainerById("mcmcp")
        //#else
        //$$ val container = ModList.get().getModContainerById("mcmcp")
        //#endif
        return container.get().modInfo.version.toString()
    }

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
        //#if MC >= 12106
        GameShuttingDownEvent.BUS.addListener(Consumer<GameShuttingDownEvent> { action() })
        //#else
        //$$ listen<GameShuttingDownEvent> { action() }
        //#endif
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        //#if MC >= 12106
        TickEvent.ClientTickEvent.Pre.BUS.addListener(Consumer<TickEvent.ClientTickEvent.Pre> { action(Minecraft.getInstance()) })
        //#else
        //$$ listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.START) action(Minecraft.getInstance()) }
        //#endif
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        //#if MC >= 12106
        TickEvent.ClientTickEvent.Post.BUS.addListener(Consumer<TickEvent.ClientTickEvent.Post> { action(Minecraft.getInstance()) })
        //#else
        //$$ listen<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.END) action(Minecraft.getInstance()) }
        //#endif
    }

    //#if MC < 12106
    //$$ internal lateinit var modBus: net.minecraftforge.eventbus.api.IEventBus
    //$$
    //$$ private inline fun <reified T : net.minecraftforge.eventbus.api.Event> listen(noinline action: (T) -> Unit) {
    //$$     net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, T::class.java) { action(it) }
    //$$ }
    //#endif

    fun registerKey(mapping: KeyMapping): KeyMapping {
        //#if MC >= 12109
        RegisterKeyMappingsEvent.BUS.addListener(Consumer<RegisterKeyMappingsEvent> { it.register(mapping) })
        //#elseif MC >= 12106
        //$$ RegisterKeyMappingsEvent.getBus(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().modBusGroup)
        //$$     .addListener(Consumer<RegisterKeyMappingsEvent> { it.register(mapping) })
        //#else
        //$$ modBus.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, RegisterKeyMappingsEvent::class.java) { it.register(mapping) }
        //#endif
        return mapping
    }

    fun boundKey(mapping: KeyMapping): InputConstants.Key = mapping.key

    /** Calls [action] every time a screen has built its widgets, with a way to add one more. */
    fun onScreenInit(action: (client: Minecraft, screen: Screen, addWidget: (AbstractWidget) -> Unit) -> Unit) {
        val listener = { event: ScreenEvent.Init.Post -> action(Minecraft.getInstance(), event.screen) { event.addListener(it) } }
        //#if MC >= 12106
        ScreenEvent.Init.Post.BUS.addListener(Consumer<ScreenEvent.Init.Post>(listener))
        //#else
        //$$ listen<ScreenEvent.Init.Post>(listener)
        //#endif
    }

    /** Calls [onPress] when [mapping] is pressed while a screen is open, and keeps the press from the screen. */
    fun onScreenKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        //#if MC >= 12106
        ScreenEvent.KeyPressed.Pre.BUS.addListener(
            Predicate<ScreenEvent.KeyPressed.Pre> { event ->
                //#if MC >= 12109
                val pressed = mapping.matches(event.info)
                //#else
                //$$ val pressed = mapping.matches(event.keyCode, event.scanCode)
                //#endif
                if (pressed) onPress(Minecraft.getInstance())
                pressed
            },
        )
        //#else
        //$$ listen<ScreenEvent.KeyPressed.Pre> { event ->
        //$$     if (mapping.matches(event.keyCode, event.scanCode)) {
        //$$         event.isCanceled = true
        //$$         onPress(Minecraft.getInstance())
        //$$     }
        //$$ }
        //#endif
    }

    fun onScreenDrawn(draw: (GuiGraphicsExtractor) -> Unit) {
        //#if MC >= 12106
        ScreenEvent.Render.Post.BUS.addListener(Consumer<ScreenEvent.Render.Post> { draw(it.guiGraphics) })
        //#else
        //$$ listen<ScreenEvent.Render.Post> { draw(it.guiGraphics) }
        //#endif
    }

    fun onHud(id: String, draw: (GuiGraphicsExtractor) -> Unit) {
        // Fired right before the chat is drawn, which happens in every frame of the HUD.
        //#if MC >= 12106
        CustomizeGuiOverlayEvent.Chat.BUS.addListener(Consumer<CustomizeGuiOverlayEvent.Chat> { draw(it.guiGraphics) })
        //#else
        //$$ listen<CustomizeGuiOverlayEvent.Chat> { draw(it.guiGraphics) }
        //#endif
    }

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        //#if MC >= 12106
        ClientChatReceivedEvent.BUS.addListener(
            Consumer<ClientChatReceivedEvent> { listener("chat", senderName(it), it.message.string) },
        )
        SystemMessageReceivedEvent.BUS.addListener(
            Consumer<SystemMessageReceivedEvent> { listener(if (it.isOverlay) "action_bar" else "system", null, it.message.string) },
        )
        //#else
        //$$ listen<ClientChatReceivedEvent> { event ->
        //$$     val system = event as? ClientChatReceivedEvent.System
        //$$     when {
        //$$         system == null -> listener("chat", senderName(event), event.message.string)
        //$$         system.isOverlay -> listener("action_bar", null, event.message.string)
        //$$         else -> listener("system", null, event.message.string)
        //$$     }
        //$$ }
        //#endif
    }

    private fun senderName(event: ClientChatReceivedEvent): String? {
        val profile = Minecraft.getInstance().connection?.getPlayerInfo(event.sender)?.profile ?: return null
        //#if MC >= 12109
        return profile.name()
        //#else
        //$$ return profile.name
        //#endif
    }

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (Component) -> Boolean) {
        //#if MC >= 12106
        SystemMessageReceivedEvent.BUS.addListener(
            Predicate<SystemMessageReceivedEvent> { !it.isOverlay && !allow(it.message) },
        )
        //#else
        //$$ listen<ClientChatReceivedEvent.System> { event ->
        //$$     if (!event.isOverlay && !allow(event.message)) event.isCanceled = true
        //$$ }
        //#endif
    }
}
