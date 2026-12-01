package io.github.dnlblasco.mcmcp.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.serialization.Codec
import java.util.Optional
//#if MC >= 12106
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
//#else
//$$ import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
//#endif
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.Camera
//#if MC >= 12100
import net.minecraft.client.DeltaTracker
//#else
//#endif
import net.minecraft.client.Minecraft
import net.minecraft.client.OptionInstance
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Overlay
import net.minecraft.client.gui.screens.Screen
//#if MC >= 12109
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
//#endif
//#if MC < 12102
//$$ import org.lwjgl.glfw.GLFW
//#endif
import net.minecraft.client.gui.screens.TitleScreen
import com.mojang.blaze3d.platform.NativeImage
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.minecraft.SharedConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.core.Direction
import net.minecraft.core.Vec3i
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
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

    fun canUseCommands(player: LocalPlayer): Boolean =
        //#if MC >= 12111
        player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
        //#else
        //$$ player.hasPermissions(2)
        //#endif

    fun clickAt(screen: Screen, x: Double, y: Double, button: Int) {
        //#if MC >= 12109
        val event = MouseButtonEvent(x, y, MouseButtonInfo(button, 0))
        screen.mouseClicked(event, false)
        screen.mouseReleased(event)
        //#else
        //$$ screen.mouseClicked(x, y, button)
        //$$ screen.mouseReleased(x, y, button)
        //#endif
    }

    fun typeChar(target: GuiEventListener, codePoint: Int) {
        //#if MC >= 12109
        target.charTyped(CharacterEvent(codePoint, 0))
        //#else
        //$$ Character.toChars(codePoint).forEach { target.charTyped(it, 0) }
        //#endif
    }

    fun pressEnter(screen: Screen) {
        //#if MC >= 12109
        screen.keyPressed(KeyEvent(InputConstants.KEY_RETURN, 0, 0))
        //#else
        //$$ screen.keyPressed(InputConstants.KEY_RETURN, 0, 0)
        //#endif
    }

    fun createPanicKey(): KeyMapping {
        //#if MC >= 12109
        return KeyMapping("key.mcmcp.panic", InputConstants.KEY_F10, KeyMapping.Category.MISC)
        //#else
        //$$ return KeyMapping("key.mcmcp.panic", InputConstants.KEY_F10, "key.categories.misc")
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

    fun leaveWorld(client: Minecraft) {
        //#if MC >= 12109
        client.disconnectFromWorld(Component.literal("Disconnected"))
        //#elseif MC >= 12106
        //$$ client.level?.disconnect(Component.literal("Disconnected"))
        //$$ client.disconnectWithSavingScreen()
        //$$ client.setScreen(TitleScreen())
        //#elseif MC >= 12002
        //$$ client.level?.disconnect()
        //$$ client.disconnect()
        //$$ client.setScreen(TitleScreen())
        //#else
        //$$ client.level?.disconnect()
        //$$ client.clearLevel()
        //$$ client.setScreen(TitleScreen())
        //#endif
    }

    fun gameVersion(): String {
        //#if MC >= 12106
        return SharedConstants.getCurrentVersion().name()
        //#else
        //$$ return SharedConstants.getCurrentVersion().name
        //#endif
    }

    fun dataVersion(): Int {
        //#if MC >= 12106
        return SharedConstants.getCurrentVersion().dataVersion().version()
        //#else
        //$$ return SharedConstants.getCurrentVersion().dataVersion.version
        //#endif
    }

    fun cameraPosition(camera: Camera): Vec3 {
        //#if MC >= 12106
        return camera.position()
        //#else
        //$$ return camera.position
        //#endif
    }

    fun screenshot(target: RenderTarget, consumer: (NativeImage) -> Unit) {
        //#if MC >= 12105
        Screenshot.takeScreenshot(target) { consumer(it) }
        //#else
        //$$ consumer(Screenshot.takeScreenshot(target))
        //#endif
    }

    fun selectedSlot(inventory: Inventory): Int {
        //#if MC >= 12105
        return inventory.selectedSlot
        //#else
        //$$ return inventory.selected
        //#endif
    }

    fun selectSlot(inventory: Inventory, slot: Int) {
        //#if MC >= 12105
        inventory.selectedSlot = slot
        //#else
        //$$ inventory.selected = slot
        //#endif
    }

    fun selectedItem(inventory: Inventory): ItemStack {
        //#if MC >= 12105
        return inventory.selectedItem
        //#else
        //$$ return inventory.getSelected()
        //#endif
    }

    fun minY(level: Level): Int {
        //#if MC >= 12102
        return level.minY
        //#else
        //$$ return level.minBuildHeight
        //#endif
    }

    fun maxY(level: Level): Int {
        //#if MC >= 12102
        return level.maxY
        //#else
        //$$ return level.maxBuildHeight - 1
        //#endif
    }

    fun normal(direction: Direction): Vec3i {
        //#if MC >= 12102
        return direction.unitVec3i
        //#else
        //$$ return direction.normal
        //#endif
    }

    fun isIconified(client: Minecraft): Boolean {
        //#if MC >= 12102
        return client.window.isIconified
        //#else
        //$$ return GLFW.glfwGetWindowAttrib(client.window.window, GLFW.GLFW_ICONIFIED) != 0
        //#endif
    }

    /** The pixels of [image] as ARGB. */
    fun pixels(image: NativeImage): IntArray {
        //#if MC >= 12102
        return image.pixels
        //#elseif MC >= 11904
        //$$ val abgr = image.pixelsRGBA
        //$$ return IntArray(abgr.size) { (abgr[it] and 0xFF00FF00.toInt()) or (abgr[it] and 0xFF shl 16) or (abgr[it] ushr 16 and 0xFF) }
        //#else
        //$$ val abgr = IntArray(image.width * image.height) { image.getPixelRGBA(it % image.width, it / image.width) }
        //$$ return IntArray(abgr.size) { (abgr[it] and 0xFF00FF00.toInt()) or (abgr[it] and 0xFF shl 16) or (abgr[it] ushr 16 and 0xFF) }
        //#endif
    }

    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        //#if MC >= 12106
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mcmcp", id)) { graphics, _ -> draw(graphics) }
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

    fun renderLevel(renderer: GameRenderer) {
        //#if MC >= 12100
        renderer.renderLevel(DeltaTracker.ONE)
        //#elseif MC >= 12005
        //$$ renderer.renderLevel(1f, 0L)
        //#else
        //$$ renderer.renderLevel(1f, 0L, com.mojang.blaze3d.vertex.PoseStack())
        //#endif
    }
}
