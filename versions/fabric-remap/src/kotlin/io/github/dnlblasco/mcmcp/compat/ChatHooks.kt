package io.github.dnlblasco.mcmcp.compat

//#if MC < 11903
//$$ /** Chat events fed by mixins, for the versions where Fabric API has none. */
//$$ object ChatHooks {
//$$     private val listeners = java.util.concurrent.CopyOnWriteArrayList<(String, String) -> Unit>()
//$$     private val filters = java.util.concurrent.CopyOnWriteArrayList<(net.minecraft.network.chat.Component) -> Boolean>()
//$$ 
//$$     fun onMessage(listener: (kind: String, text: String) -> Unit) {
//$$         listeners += listener
//$$     }
//$$ 
//$$     fun filter(allow: (net.minecraft.network.chat.Component) -> Boolean) {
//$$         filters += allow
//$$     }
//$$ 
//$$     /** Returns false if the message must not be shown. */
//$$     @JvmStatic
//$$     fun message(kind: String, message: net.minecraft.network.chat.Component): Boolean {
//$$         if (filters.any { !it(message) }) return false
//$$         listeners.forEach { it(kind, message.string) }
//$$         return true
//$$     }
//$$ }
//#endif
