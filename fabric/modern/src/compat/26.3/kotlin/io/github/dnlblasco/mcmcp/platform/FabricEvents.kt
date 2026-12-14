package io.github.dnlblasco.mcmcp.platform

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.resources.Identifier

internal object FabricEvents {
    fun onHud(id: String, draw: (GuiGraphicsExtractor) -> Unit) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
    }

    fun onScreenDrawn(screen: Screen, draw: (GuiGraphicsExtractor) -> Unit) {
        ScreenEvents.afterExtract(screen).register { _, graphics, _, _, _ -> draw(graphics) }
    }

    fun onScreenKey(screen: Screen, mapping: KeyMapping, onPress: () -> Unit) {
        ScreenKeyboardEvents.allowKeyPress(screen).register { _, event ->
            val pressed = mapping.matches(event)
            if (pressed) onPress()
            !pressed
        }
    }
}
