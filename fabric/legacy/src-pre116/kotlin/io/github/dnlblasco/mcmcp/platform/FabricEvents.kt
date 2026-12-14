package io.github.dnlblasco.mcmcp.platform

import com.mojang.blaze3d.vertex.PoseStack
import io.github.dnlblasco.mcmcp.compat.GuiGraphics
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback

internal object FabricEvents {
    fun onHud(id: String, draw: (GuiGraphics) -> Unit) {
        HudRenderCallback.EVENT.register { draw(GuiGraphics(PoseStack())) }
    }
}
