package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Frame
import io.github.dnlblasco.mcmcp.tools.Viewpoint
import io.github.dnlblasco.mcmcp.tools.ViewCamera
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen

/**
 * Looks at the world from anywhere with the game's main camera, so the player sees what is being looked at. The
 * camera flies to the viewpoint, takes the picture and goes back. The player itself does not move.
 */
class BuildCamera(
    private val client: Minecraft,
    private val bridge: ClientBridge,
    private val screen: ScreenCapture,
) : ViewCamera {
    @Synchronized
    override fun capture(viewpoint: Viewpoint): Frame {
        val start = bridge.call {
            if (client.level == null || client.player == null) throw ToolException("No world is loaded. Use world_open or server_connect first.")
            if (client.gui.screen() is PauseScreen) client.gui.setScreen(null)
            client.gui.screen()?.let { throw ToolException("A screen is open (${it.javaClass.simpleName}), close it to look at the world.") }
            val camera = client.gameRenderer.mainCamera()
            val position = camera.position()
            val player = client.player!!
            Viewpoint(position.x, position.y, position.z, player.yRot.toDouble(), player.xRot.toDouble())
        }
        try {
            for (step in 1..FLIGHT_STEPS) {
                if (!ControlState.enabled) throw ToolException("Stopped: the player pressed the panic key.")
                val t = step / FLIGHT_STEPS.toDouble()
                move(between(start, viewpoint, t * t * (3 - 2 * t)))
                Thread.sleep(35)
            }
            // Time for the game to build the chunks that have just come into view.
            Thread.sleep(SETTLE_MS)
            return screen.capture(hideHud = true)
        } finally {
            bridge.call { ControlState.cameraPose = null }
        }
    }

    private fun move(pose: Viewpoint) = bridge.call {
        ControlState.cameraPose = doubleArrayOf(pose.x, pose.y, pose.z, pose.yaw, pose.pitch)
    }

    private fun between(a: Viewpoint, b: Viewpoint, t: Double): Viewpoint {
        fun mix(from: Double, to: Double) = from + (to - from) * t
        val turn = ((b.yaw - a.yaw) % 360 + 540) % 360 - 180
        return Viewpoint(mix(a.x, b.x), mix(a.y, b.y), mix(a.z, b.z), a.yaw + turn * t, mix(a.pitch, b.pitch))
    }

    private companion object {
        const val FLIGHT_STEPS = 16
        const val SETTLE_MS = 1200L
    }
}
