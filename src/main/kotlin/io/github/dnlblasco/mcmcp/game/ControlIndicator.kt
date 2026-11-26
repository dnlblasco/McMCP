package io.github.dnlblasco.mcmcp.game

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

/**
 * Tells the player that the game is being controlled and how to stop it, and frees the mouse meanwhile so that
 * moving it does not interfere with whatever is being done.
 */
fun registerControlIndicator(panicKey: KeyMapping) {
    fun draw(graphics: GuiGraphicsExtractor) {
        val client = Minecraft.getInstance()
        if (!ControlState.isActive || client.gui.hud.isHidden) return
        val font = client.font
        val title = Component.literal("AI is controlling Minecraft")
        val hint = if (panicKey.isUnbound) {
            Component.literal("Bind \"McMCP: toggle remote control\" to be able to stop it")
        } else {
            Component.literal("Press ").append(panicKey.translatedKeyMessage).append(" to stop")
        }
        val width = maxOf(font.width(title) + 10, font.width(hint)) + 12
        graphics.fill(4, 4, 4 + width, 30, 0xB0000000.toInt())
        graphics.fill(4, 4, 6, 30, 0xFFFF5555.toInt())
        // Blinks once a second, like a recording light.
        if (System.currentTimeMillis() / 500 % 2 == 0L) graphics.fill(10, 10, 15, 15, 0xFFFF5555.toInt())
        graphics.text(font, title, 19, 9, 0xFFFFFFFF.toInt())
        graphics.text(font, hint, 10, 20, 0xFFAAAAAA.toInt())
    }

    HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mcmcp", "control_indicator")) { draw(it) }
    // The HUD is not drawn in the main menu or behind most screens.
    ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
        ScreenEvents.afterExtract(screen).register { _, graphics -> draw(graphics) }
    }

    var released = false
    ClientTickEvents.END_CLIENT_TICK.register { client ->
        val mouse = client.mouseHandler
        if (ControlState.isActive) {
            if (mouse.isMouseGrabbed) mouse.releaseMouse()
            released = true
        } else if (released) {
            released = false
            if (client.isWindowActive && client.level != null && client.gui.screen() == null) mouse.grabMouse()
        }
    }
}
