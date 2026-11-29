package io.github.dnlblasco.mcmcp.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.serialization.Codec
import java.util.Optional
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.Camera
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.OptionInstance
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Overlay
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.renderer.GameRenderer
//#if MC >= 12111
import net.minecraft.client.renderer.PanoramicScreenshotParameters
//#endif
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
//#if MC >= 12111
import net.minecraft.server.permissions.Permissions
//#endif
import net.minecraft.resources.Identifier

/** The calls that differ between Minecraft versions, for 1.21.11 and older. */
object Compat {
    fun screen(client: Minecraft): Screen? = client.screen

    fun setScreen(client: Minecraft, screen: Screen?) = client.setScreen(screen)

    fun overlay(client: Minecraft): Overlay? = client.overlay

    fun openPauseMenu(client: Minecraft) = client.pauseGame(false)

    fun mainCamera(client: Minecraft): Camera = client.gameRenderer.mainCamera

    fun isHudHidden(client: Minecraft): Boolean = client.options.hideGui

    fun setHudHidden(client: Minecraft, hidden: Boolean) {
        client.options.hideGui = hidden
    }

    fun showOverlayMessage(client: Minecraft, message: Component) = client.gui.setOverlayMessage(message, false)

    fun enterKey(): KeyEvent = KeyEvent(InputConstants.KEY_RETURN, 0, 0)

    fun characterEvent(codePoint: Int): CharacterEvent = CharacterEvent(codePoint, 0)

    fun canUseCommands(player: LocalPlayer): Boolean =
        //#if MC >= 12111
        player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
        //#else
        //$$ player.hasPermissions(2)
        //#endif

    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
    }

    fun onScreenDrawn(screen: Screen, draw: (GuiGraphics) -> Unit) {
        ScreenEvents.afterRender(screen).register { _, graphics, _, _, _ -> draw(graphics) }
    }

    fun mainRenderTarget(client: Minecraft): RenderTarget = client.mainRenderTarget

    fun setPanoramic(client: Minecraft, enabled: Boolean) {
        //#if MC >= 12111
        val forward = client.player?.lookAngle?.toVector3f()
        client.gameRenderer.setPanoramicScreenshotParameters(if (enabled && forward != null) PanoramicScreenshotParameters(forward) else null)
        //#else
        //$$ client.gameRenderer.setPanoramicMode(enabled)
        //#endif
    }

    fun validate(option: OptionInstance<Any>, value: Any): Optional<Any> {
        // The interface with validateValue is package-private and obfuscated, so it is found by its shape: it is
        // the one that declares a codec, and validateValue is its only method from a value to an Optional.
        fun find(type: Class<*>): Class<*>? {
            if (type.isInterface && type.declaredMethods.any { it.parameterCount == 0 && it.returnType == Codec::class.java }) return type
            return (type.interfaces.asSequence() + listOfNotNull(type.superclass)).mapNotNull(::find).firstOrNull()
        }
        for (field in OptionInstance::class.java.declaredFields) {
            if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val values = field.get(option) ?: continue
            val valueSet = find(values.javaClass)?.takeIf { it.enclosingClass == OptionInstance::class.java } ?: continue
            val validate = valueSet.declaredMethods.firstOrNull {
                it.parameterCount == 1 && it.parameterTypes[0] == Any::class.java && it.returnType == Optional::class.java
            } ?: continue
            validate.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return validate.invoke(values, value) as Optional<Any>
        }
        return Optional.of(value)
    }

    fun prepareFrame(renderer: GameRenderer) {}

    fun renderLevel(renderer: GameRenderer) = renderer.renderLevel(DeltaTracker.ONE)
}
