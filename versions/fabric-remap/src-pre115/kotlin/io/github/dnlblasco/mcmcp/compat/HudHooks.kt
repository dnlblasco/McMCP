package io.github.dnlblasco.mcmcp.compat

import java.util.concurrent.CopyOnWriteArrayList

/** The HUD event, fed by a mixin, for the versions whose Fabric API has none. */
object HudHooks {
    private val listeners = CopyOnWriteArrayList<(GuiGraphics) -> Unit>()

    fun add(listener: (GuiGraphics) -> Unit) {
        listeners += listener
    }

    @JvmStatic
    fun drawn() {
        listeners.forEach { it(GuiGraphics()) }
    }
}
