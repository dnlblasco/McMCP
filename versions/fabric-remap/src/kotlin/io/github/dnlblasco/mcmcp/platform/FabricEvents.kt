package io.github.dnlblasco.mcmcp.platform

//#if MC >= 12106
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
//#else
//$$ import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
//#endif
//#if MC < 12000
//$$ import io.github.dnlblasco.mcmcp.compat.GuiGraphics
//#endif
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.minecraft.client.KeyMapping
//#if MC >= 12000
import net.minecraft.client.gui.GuiGraphics
//#endif
import net.minecraft.client.gui.screens.Screen

internal object FabricEvents {
    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        //#if MC >= 12111
        HudElementRegistry.addLast(net.minecraft.resources.Identifier.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
        //#elseif MC >= 12106
        //$$ HudElementRegistry.addLast(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
        //#elseif MC >= 12000
        //$$ HudRenderCallback.EVENT.register { graphics, _ -> draw(graphics) }
        //#else
        //$$ HudRenderCallback.EVENT.register { pose, _ -> draw(GuiGraphics(pose)) }
        //#endif
    }

    fun onScreenDrawn(screen: Screen, draw: (GuiGraphics) -> Unit) {
        //#if MC >= 12000
        ScreenEvents.afterRender(screen).register { _, graphics, _, _, _ -> draw(graphics) }
        //#else
        //$$ ScreenEvents.afterRender(screen).register { _, pose, _, _, _ -> draw(GuiGraphics(pose)) }
        //#endif
    }

    fun onScreenKey(screen: Screen, mapping: KeyMapping, onPress: () -> Unit) {
        //#if MC >= 12109
        ScreenKeyboardEvents.allowKeyPress(screen).register { _, event ->
            val pressed = mapping.matches(event)
            if (pressed) onPress()
            !pressed
        }
        //#else
        //$$ ScreenKeyboardEvents.allowKeyPress(screen).register { _, key, scancode, _ ->
        //$$     val pressed = mapping.matches(key, scancode)
        //$$     if (pressed) onPress()
        //$$     !pressed
        //$$ }
        //#endif
    }
}
