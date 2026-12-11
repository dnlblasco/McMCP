package io.github.dnlblasco.mcmcp.compat

import io.github.dnlblasco.mcmcp.mixin.KeyMappingAccessor
import io.github.dnlblasco.mcmcp.mixin.OptionsAccessor
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import java.util.concurrent.CopyOnWriteArrayList

/** Lifecycle and tick events, fed by a mixin. */
object ClientHooks {
    private val started = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val stopping = CopyOnWriteArrayList<() -> Unit>()
    private val tickStart = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val tickEnd = CopyOnWriteArrayList<(Minecraft) -> Unit>()
    private val keys = CopyOnWriteArrayList<KeyMapping>()
    private var running = false

    fun onStarted(action: (Minecraft) -> Unit) {
        started += action
    }

    fun onStopping(action: () -> Unit) {
        stopping += action
    }

    fun onTickStart(action: (Minecraft) -> Unit) {
        tickStart += action
    }

    fun onTickEnd(action: (Minecraft) -> Unit) {
        tickEnd += action
    }

    fun registerKey(mapping: KeyMapping): KeyMapping {
        val categories = KeyMappingAccessor.`mcmcp$categories`()
        if (mapping.category !in categories) categories[mapping.category] = (categories.values.maxOrNull() ?: 0) + 1
        keys += mapping
        return mapping
    }

    @JvmStatic
    fun tickStarted(client: Minecraft) {
        if (!running) {
            running = true
            // The options do not exist yet when mods initialize, so their keys are added now and then loaded.
            val options = client.options
            (options as OptionsAccessor).`mcmcp$setKeyMappings`(options.keyMappings + keys)
            options.load()
            KeyMapping.resetMapping()
            started.forEach { it(client) }
        }
        tickStart.forEach { it(client) }
    }

    @JvmStatic
    fun tickEnded(client: Minecraft) {
        tickEnd.forEach { it(client) }
    }

    @JvmStatic
    fun stopped() {
        stopping.forEach { it() }
    }
}
