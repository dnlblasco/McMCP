package io.github.dnlblasco.mcmcp.compat

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextComponent

/** The part of the game's own CycleButton, added in 1.17, that the settings screens use. */
class CycleButton private constructor() {
    class Builder(private val on: Component?, private val off: Component?) {
        private var value = false
        private var valueOnly = false

        fun withInitialValue(initial: Boolean) = apply { value = initial }

        fun displayOnlyValue() = apply { valueOnly = true }

        fun create(x: Int, y: Int, width: Int, height: Int, label: Component, changed: (Any?, Boolean) -> Unit): Button {
            fun text(): Component {
                val shown = (if (value) on else off) ?: TextComponent(if (value) "ON" else "OFF")
                return if (valueOnly) shown else TextComponent(label.string + ": " + shown.string)
            }
            return Button(x, y, width, height, text().coloredString) { button ->
                value = !value
                button.message = text().coloredString
                changed(button, value)
            }
        }
    }

    companion object {
        fun onOffBuilder(initial: Boolean) = Builder(null, null).withInitialValue(initial)

        fun booleanBuilder(on: Component, off: Component) = Builder(on, off)
    }
}
