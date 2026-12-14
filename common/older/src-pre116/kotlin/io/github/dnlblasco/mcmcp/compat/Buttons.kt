package io.github.dnlblasco.mcmcp.compat

//#if MC < 11903
//$$ /** Button.builder, which the game has since 1.19.3. */
//$$ class ButtonBuilder(private val text: net.minecraft.network.chat.Component, private val onPress: (net.minecraft.client.gui.components.Button) -> Unit) {
//$$     private var x = 0
//$$     private var y = 0
//$$     private var width = 150
//$$     private var height = 20
//$$ 
//$$     fun bounds(x: Int, y: Int, width: Int, height: Int) = apply {
//$$         this.x = x
//$$         this.y = y
//$$         this.width = width
//$$         this.height = height
//$$     }
//$$ 
//$$     fun build() = net.minecraft.client.gui.components.Button(x, y, width, height, text.coloredString) { onPress(it) }
//$$ }
//$$ 
//$$ fun buttonBuilder(text: net.minecraft.network.chat.Component, onPress: (net.minecraft.client.gui.components.Button) -> Unit) = ButtonBuilder(text, onPress)
//#endif
