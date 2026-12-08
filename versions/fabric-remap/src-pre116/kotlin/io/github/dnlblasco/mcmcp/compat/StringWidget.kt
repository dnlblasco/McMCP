package io.github.dnlblasco.mcmcp.compat

/** A line of text in a screen. */
class StringWidget(x: Int, y: Int, width: Int, height: Int, text: net.minecraft.network.chat.Component, private val font: net.minecraft.client.gui.Font) :
    net.minecraft.client.gui.components.AbstractWidget(x, y, width, height, text.coloredString) {
    init {
        active = false
    }

    override fun renderButton(mouseX: Int, mouseY: Int, partialTick: Float) {
        font.drawShadow(message, x.toFloat(), y.toFloat(), -1)
    }
}
