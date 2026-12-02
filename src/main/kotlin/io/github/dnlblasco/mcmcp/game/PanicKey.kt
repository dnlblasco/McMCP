package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/** Registers the key that lets the player take back control at any time, in game or in a menu. */
fun registerPanicKey(scheduler: TaskScheduler): KeyMapping {
    val mapping = Platform.registerKey(
        Compat.createPanicKey(),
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

    Platform.onTickEnd { client ->
        while (mapping.consumeClick()) trigger(client)
    }
    // Key mappings are not processed while a screen is open.
    Platform.onScreenKey(mapping, ::trigger)
    return mapping
}
