package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import java.nio.file.Path
import java.util.function.Consumer
import java.util.function.Predicate
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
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

    fun onScreenDrawn(draw: (GuiGraphics) -> Unit) {
        //#if MC >= 12000
        listen<ScreenEvent.Render.Post> { draw(it.guiGraphics) }
        //#else
//$$ listen<ScreenEvent.Render.Post> { draw(GuiGraphics(it.poseStack)) }
        //#endif
    }

    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        // Fired right before the chat is drawn, which happens in every frame of the HUD.
        //#if MC >= 12000
        listen<CustomizeGuiOverlayEvent.Chat> { draw(it.guiGraphics) }
        //#else
//$$ listen<CustomizeGuiOverlayEvent.Chat> { draw(GuiGraphics(it.poseStack)) }
        //#endif
    }

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        listen<ClientChatReceivedEvent> { event ->
            //#if MC >= 11902
            val system = event as? ClientChatReceivedEvent.System
            val kind = when {
                system == null -> "chat"
                system.isOverlay -> "action_bar"
                else -> "system"
            }
            //#else
//$$ val kind = if (isSystem(event)) "system" else "chat"
            //#endif
            listener(kind, if (kind == "chat") senderName(event) else null, event.message.string)
        }
    }

    //#if MC < 11902
//$$ private fun isSystem(event: ClientChatReceivedEvent): Boolean {
    //#if MC >= 11901
//$$     return event.isSystem
    //#else
//$$     return event.chatSender == null || event.chatSender?.uuid() == java.util.UUID(0, 0)
    //#endif
//$$ }
    //#endif

    private fun senderName(event: ClientChatReceivedEvent): String? {
        //#if MC >= 11903
        val id = event.sender
        //#elseif MC >= 11901
//$$ val id = event.messageSigner?.profileId() ?: return null
        //#else
//$$ val id = event.chatSender?.uuid() ?: return null
        //#endif
        return Minecraft.getInstance().connection?.getPlayerInfo(id)?.profile?.name
    }

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (Component) -> Boolean) {
        //#if MC >= 11902
        listen<ClientChatReceivedEvent.System> { event ->
            if (!event.isOverlay && !allow(event.message)) event.isCanceled = true
        }
        //#else
//$$ listen<ClientChatReceivedEvent> { event ->
//$$     if (isSystem(event) && !allow(event.message)) event.isCanceled = true
//$$ }
        //#endif
    }
}
