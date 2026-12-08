package io.github.dnlblasco.mcmcp.compat

import net.minecraft.client.Minecraft

private var previousFov: Double? = null

/** The game has no panoramic mode before 1.17, so the field of view is widened by hand while capturing. */
fun setPanoramicFov(client: Minecraft, enabled: Boolean) {
    if (enabled) {
        if (previousFov == null) previousFov = client.options.fov
        client.options.fov = 90.0
    } else {
        previousFov?.let { client.options.fov = it }
        previousFov = null
    }
}
