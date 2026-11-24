package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Camera
import io.github.dnlblasco.mcmcp.tools.Frame
import java.util.concurrent.CompletableFuture
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult

/**
 * Renders the world from the player's position at any angle without turning the player: the view is drawn and
 * read back between two frames, the same way the game takes its own panoramic screenshots, so it is never presented.
 */
class OffscreenCamera(private val client: Minecraft, private val bridge: ClientBridge) : Camera {
    override fun capture(yaw: Double, pitch: Double, height: Int): Frame = bridge.callAsync {
        val player = client.player?.takeIf { client.level != null }
            ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")
        if (client.window.isIconified) {
            throw ToolException("The Minecraft window is minimized, so nothing is being rendered. Restore it and try again.")
        }
        val result = CompletableFuture<Frame>()
        val renderer = client.gameRenderer
        val camera = renderer.mainCamera()
        val yRot = player.yRot
        val xRot = player.xRot
        val yRotO = player.yRotO
        val xRotO = player.xRotO
        try {
            ControlState.cameraHeight = freeHeight(height)
            renderer.setRenderBlockOutline(false)
            camera.enablePanoramicMode()
            player.yRot = yaw.toFloat()
            player.xRot = pitch.toFloat()
            player.yRotO = player.yRot
            player.xRotO = player.xRot
            renderer.update(DeltaTracker.ONE)
            renderer.extract(DeltaTracker.ONE, true)
            renderer.renderLevel()
            Screenshot.takeScreenshot(renderer.mainRenderTarget()) { image ->
                try {
                    image.use { result.complete(Frame(it.width, it.height, it.pixels)) }
                } catch (e: Throwable) {
                    result.completeExceptionally(e)
                }
            }
        } finally {
            ControlState.cameraHeight = 0.0
            player.yRot = yRot
            player.xRot = xRot
            player.yRotO = yRotO
            player.xRotO = xRotO
            camera.disablePanoramicMode()
            renderer.setRenderBlockOutline(true)
            // Put the camera back where the next regular frame expects it.
            renderer.update(DeltaTracker.ONE)
            renderer.extract(DeltaTracker.ONE, true)
        }
        result
    }

    /** How far the camera can rise above the eyes without going through a ceiling. */
    private fun freeHeight(height: Int): Double {
        if (height == 0) return 0.0
        val player = client.player!!
        val eye = player.eyePosition
        val hit = client.level!!.clip(
            ClipContext(eye, eye.add(0.0, height.toDouble(), 0.0), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player),
        )
        return if (hit.type == HitResult.Type.MISS) height.toDouble() else (hit.location.y - eye.y - 0.2).coerceAtLeast(0.0)
    }
}
