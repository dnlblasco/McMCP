package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Frame
import java.util.concurrent.CompletableFuture
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot

class ScreenCapture(private val client: Minecraft, private val bridge: ClientBridge) {
    private class Delayed(var ticksLeft: Int, val action: () -> Unit)

    // Only touched on the client thread.
    private val delayed = mutableListOf<Delayed>()

    init {
        ClientTickEvents.END_CLIENT_TICK.register {
            val due = delayed.filter { --it.ticksLeft <= 0 }
            delayed.removeAll(due)
            due.forEach { it.action() }
        }
    }

    /** Captures the next available frame. Must not be called from the client thread. */
    fun capture(hideHud: Boolean): Frame = bridge.callAsync {
        if (client.window.isIconified) {
            throw ToolException("The Minecraft window is minimized, so nothing is being rendered. Restore it and try again.")
        }
        val result = CompletableFuture<Frame>()
        if (hideHud && !Compat.isHudHidden(client)) {
            Compat.setHudHidden(client, true)
            // Give the game time to render a frame without the HUD.
            delayed += Delayed(FRAME_SETTLE_TICKS) {
                grab(result)
                Compat.setHudHidden(client, false)
            }
        } else {
            grab(result)
        }
        result
    }

    private fun grab(result: CompletableFuture<Frame>) {
        try {
            Screenshot.takeScreenshot(Compat.mainRenderTarget(client)) { image ->
                try {
                    image.use { result.complete(Frame(it.width, it.height, it.pixels)) }
                } catch (e: Throwable) {
                    result.completeExceptionally(e)
                }
            }
        } catch (e: Throwable) {
            result.completeExceptionally(e)
        }
    }

    private companion object {
        const val FRAME_SETTLE_TICKS = 3
    }
}
