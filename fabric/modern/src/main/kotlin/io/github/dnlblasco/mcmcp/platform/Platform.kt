package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import java.nio.file.Path
//#if MC >= 11903
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
//#else
//$$ import io.github.dnlblasco.mcmcp.compat.ChatHooks
//#endif
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Everything the mod needs from the mod loader. Each loader has its own implementation of this object. */
object Platform {
    fun configDir(): Path = FabricLoader.getInstance().configDir

    fun modVersion(): String = FabricLoader.getInstance().getModContainer("mcmcp").get().metadata.version.friendlyString

    fun onClientStarted(action: (Minecraft) -> Unit) {
        ClientLifecycleEvents.CLIENT_STARTED.register { action(it) }
    }

    fun onClientStopping(action: () -> Unit) {
        ClientLifecycleEvents.CLIENT_STOPPING.register { action() }
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        ClientTickEvents.START_CLIENT_TICK.register { action(it) }
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        ClientTickEvents.END_CLIENT_TICK.register { action(it) }
    }

    fun registerKey(mapping: KeyMapping): KeyMapping = KeyMappingHelper.registerKeyMapping(mapping)

    fun boundKey(mapping: KeyMapping): InputConstants.Key = KeyMappingHelper.getBoundKeyOf(mapping)

    /** Calls [action] every time a screen has built its widgets, with a way to add one more. */
    fun onScreenInit(action: (client: Minecraft, screen: Screen, addWidget: (AbstractWidget) -> Unit) -> Unit) {
        ScreenEvents.AFTER_INIT.register { client, screen, _, _ ->
            action(client, screen) { Screens.getWidgets(screen).add(it) }
        }
    }

    /** Calls [onPress] when [mapping] is pressed while a screen is open, and keeps the press from the screen. */
    fun onScreenKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        ScreenEvents.BEFORE_INIT.register { client, screen, _, _ ->
            FabricEvents.onScreenKey(screen, mapping) { onPress(client) }
        }
    }

    fun onScreenDrawn(draw: (GuiGraphicsExtractor) -> Unit) {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> FabricEvents.onScreenDrawn(screen, draw) }
    }

    fun onHud(id: String, draw: (GuiGraphicsExtractor) -> Unit) = FabricEvents.onHud(id, draw)

    /** Calls [listener] with every message shown to the player. The kind is chat, system or action_bar. */
    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        //#if MC >= 11903
        ClientReceiveMessageEvents.CHAT.register { message, _, sender, _, _ -> listener("chat", sender?.name, message.string) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> listener(if (overlay) "action_bar" else "system", null, message.string) }
        //#else
        //$$ ChatHooks.onMessage { kind, text -> listener(kind, null, text) }
        //#endif
    }

    /** System messages for which [allow] returns false are not shown. */
    fun filterSystemMessages(allow: (Component) -> Boolean) {
        //#if MC >= 11903
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, _ -> allow(message) }
        //#else
        //$$ ChatHooks.filter(allow)
        //#endif
    }
}
