package io.github.dnlblasco.mcmcp.compat

//#if MC < 12000
//$$ /** The drawing calls the mod needs, with the shape they have since 1.20. */
//$$ class GuiGraphics(private val pose: com.mojang.blaze3d.vertex.PoseStack) {
//$$     fun fill(x1: Int, y1: Int, x2: Int, y2: Int, color: Int) = net.minecraft.client.gui.GuiComponent.fill(pose, x1, y1, x2, y2, color)
//$$ 
//$$     fun drawString(font: net.minecraft.client.gui.Font, text: net.minecraft.network.chat.Component, x: Int, y: Int, color: Int) {
//$$         font.drawShadow(pose, text, x.toFloat(), y.toFloat(), color)
//$$     }
//$$ }
//#endif
