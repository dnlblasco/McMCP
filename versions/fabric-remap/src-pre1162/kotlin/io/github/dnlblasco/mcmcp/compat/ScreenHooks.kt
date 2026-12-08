package io.github.dnlblasco.mcmcp.compat

import com.mojang.blaze3d.vertex.PoseStack
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen

/** Screen events fed by mixins, for the versions whose Fabric API has none. */
object ScreenHooks {
    private val initListeners = CopyOnWriteArrayList<(Minecraft, Screen, (AbstractWidget) -> Unit) -> Unit>()
    private val drawListeners = CopyOnWriteArrayList<(GuiGraphics) -> Unit>()
    private val keyListeners = CopyOnWriteArrayList<Pair<KeyMapping, (Minecraft) -> Unit>>()

    fun onInit(listener: (Minecraft, Screen, (AbstractWidget) -> Unit) -> Unit) {
        initListeners += listener
    }

    fun onDrawn(listener: (GuiGraphics) -> Unit) {
        drawListeners += listener
    }

    fun onKey(mapping: KeyMapping, onPress: (Minecraft) -> Unit) {
        keyListeners += mapping to onPress
    }

    @JvmStatic
    fun initialized(screen: Screen, add: Consumer<AbstractWidget>) {
        initListeners.forEach { it(Minecraft.getInstance(), screen) { widget -> add.accept(widget) } }
    }

    @JvmStatic
    fun drawn(pose: PoseStack) {
        drawListeners.forEach { it(GuiGraphics(pose)) }
    }

    /** Returns true if the press was taken and must not reach the screen. */
    @JvmStatic
    fun pressed(key: Int, scancode: Int): Boolean {
        val client = Minecraft.getInstance()
        if (client.screen == null) return false
        val listener = keyListeners.find { it.first.matches(key, scancode) } ?: return false
        listener.second(client)
        return true
    }
}
