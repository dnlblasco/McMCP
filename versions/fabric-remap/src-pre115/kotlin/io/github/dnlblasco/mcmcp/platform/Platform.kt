package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.compat.ChatHooks
import io.github.dnlblasco.mcmcp.compat.ClientHooks
import io.github.dnlblasco.mcmcp.compat.GuiGraphics
import io.github.dnlblasco.mcmcp.compat.ScreenHooks
import io.github.dnlblasco.mcmcp.mixin.KeyMappingAccessor
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.nio.file.Path

/**
 * Everything the mod needs from the mod loader. Fabric API only has these events for the last 1.14 release, so on
 * 1.14 they come from mixins and one jar runs on all of them.
 */
object Platform {
    fun configDir(): Path = FabricLoader.getInstance().configDir

    fun modVersion(): String = FabricLoader.getInstance().getModContainer("mcmcp").get().metadata.version.friendlyString

    fun onClientStarted(action: (Minecraft) -> Unit) = ClientHooks.onStarted(action)

    fun onClientStopping(action: () -> Unit) = ClientHooks.onStopping(action)

    fun onTickStart(action: (Minecraft) -> Unit) = ClientHooks.onTickStart(action)

    fun onTickEnd(action: (Minecraft) -> Unit) = ClientHooks.onTickEnd(action)

    fun registerKey(mapping: KeyMapping): KeyMapping = ClientHooks.registerKey(mapping)

    fun boundKey(mapping: KeyMapping): InputConstants.Key = (mapping as KeyMappingAccessor).`mcmcp$key`()

    fun onScreenInit(action: (client: Minecraft, screen: Screen, addWidget: (AbstractWidget) -> Unit) -> Unit) {
        ScreenHooks.onInit(action)
    }

    fun onScreenKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        ScreenHooks.onKey(mapping, onPress)
    }

    fun onScreenDrawn(draw: (GuiGraphics) -> Unit) {
        ScreenHooks.onDrawn(draw)
    }

    fun onHud(id: String, draw: (GuiGraphics) -> Unit) = FabricEvents.onHud(id, draw)

    fun onMessage(listener: (kind: String, sender: String?, text: String) -> Unit) {
        ChatHooks.onMessage { kind, text -> listener(kind, null, text) }
    }

    fun filterSystemMessages(allow: (Component) -> Boolean) {
        ChatHooks.filter(allow)
    }
}
