package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.compat.GuiGraphics
import io.github.dnlblasco.mcmcp.compat.HudHooks

internal object FabricEvents {
    fun onHud(id: String, draw: (GuiGraphics) -> Unit) = HudHooks.add(draw)
}
