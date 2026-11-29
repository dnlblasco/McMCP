package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/** Registers the key that lets the player take back control at any time, in game or in a menu. */
fun registerPanicKey(scheduler: TaskScheduler): KeyMapping {
    val mapping = KeyMappingHelper.registerKeyMapping(
        KeyMapping("key.mcmcp.panic", InputConstants.KEY_F10, KeyMapping.Category.MISC),
    )

    fun trigger(client: Minecraft) {
        val enabled = ControlState.toggle()
        if (!enabled) {
            scheduler.cancel("Cancelled: the player pressed the panic key.")
            KeyMapping.releaseAll()
        }
        val message = if (enabled) "McMCP control enabled" else "McMCP control disabled"
        Compat.showOverlayMessage(client, Component.literal(message))
    }

    ClientTickEvents.END_CLIENT_TICK.register { client ->
        while (mapping.consumeClick()) trigger(client)
    }
    // Key mappings are not processed while a screen is open.
    ScreenEvents.BEFORE_INIT.register { client, screen, _, _ ->
        ScreenKeyboardEvents.allowKeyPress(screen).register { _, event ->
            val pressed = mapping.matches(event)
            if (pressed) trigger(client)
            !pressed
        }
    }
    return mapping
}
