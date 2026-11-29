package io.github.dnlblasco.mcmcp.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.InputConstants
import java.util.Optional
import net.minecraft.client.OptionInstance
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.Camera
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Overlay
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import net.minecraft.server.permissions.Permissions
import net.minecraft.resources.Identifier

/** The calls that differ between Minecraft versions, as they are in 26.1. */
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

    fun characterEvent(codePoint: Int): CharacterEvent = CharacterEvent(codePoint)

    fun setPanoramic(client: Minecraft, enabled: Boolean) {
        if (enabled) mainCamera(client).enablePanoramicMode() else mainCamera(client).disablePanoramicMode()
    }

    fun canUseCommands(player: LocalPlayer): Boolean = player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)

    fun onHud(id: String, draw: (GuiGraphicsExtractor) -> Unit) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
    }

    fun onScreenDrawn(screen: Screen, draw: (GuiGraphicsExtractor) -> Unit) {
        ScreenEvents.afterExtract(screen).register { _, graphics, _, _, _ -> draw(graphics) }
    }

    fun mainRenderTarget(client: Minecraft): RenderTarget = client.mainRenderTarget

    fun validate(option: OptionInstance<Any>, value: Any): Optional<Any> {
        // The interface with validateValue is package-private in this version.
        val values: Any = option.javaClass.getMethod("values").invoke(option)
        val method = Class.forName("net.minecraft.client.OptionInstance\$ValueSet").getMethod("validateValue", Any::class.java)
        method.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return method.invoke(values, value) as Optional<Any>
    }

    fun prepareFrame(renderer: GameRenderer) {
        renderer.update(DeltaTracker.ONE, true)
        renderer.extract(DeltaTracker.ONE, true)
    }

    fun renderLevel(renderer: GameRenderer) = renderer.renderLevel(DeltaTracker.ONE)
}
