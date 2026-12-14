package io.github.dnlblasco.mcmcp.compat

//#if MC < 11904
//$$ /** A line of text in a screen. The game has its own since 1.19.4. */
//$$ class StringWidget(x: Int, y: Int, width: Int, height: Int, text: net.minecraft.network.chat.Component, private val font: net.minecraft.client.gui.Font) :
//$$     net.minecraft.client.gui.components.AbstractWidget(x, y, width, height, text) {
//$$     init {
//$$         active = false
//$$     }
//$$ 
//$$     override fun renderButton(pose: com.mojang.blaze3d.vertex.PoseStack, mouseX: Int, mouseY: Int, partialTick: Float) {
//$$         font.drawShadow(pose, message, x.toFloat(), y.toFloat(), -1)
//$$     }
//$$ 
//$$     override fun updateWidgetNarration(output: net.minecraft.client.gui.narration.NarrationElementOutput) {}
//$$ }
//#endif
