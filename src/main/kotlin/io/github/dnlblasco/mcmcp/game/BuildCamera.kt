package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Frame
import io.github.dnlblasco.mcmcp.tools.Viewpoint
import io.github.dnlblasco.mcmcp.tools.ViewCamera
import net.minecraft.client.Minecraft
import java.util.Locale
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.server.permissions.Permissions
import net.minecraft.world.level.GameType

/**
 * Looks at the world from anywhere with the game's main camera, so the player sees what is being looked at. The
 * camera flies to the viewpoint and takes the picture. A player in creative who may use commands is then left there,
 * flying, so they can watch what gets built next. Otherwise the camera goes back to them.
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
            if (Compat.screen(client) is PauseScreen) Compat.setScreen(client, null)
            Compat.screen(client)?.let { throw ToolException("A screen is open (${it.javaClass.simpleName}), close it to look at the world.") }
            val camera = Compat.mainCamera(client)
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
            val frame = screen.capture(hideHud = true)
            if (ControlState.enabled) leavePlayerAt(viewpoint)
            return frame
        } finally {
            bridge.call { ControlState.cameraPose = null }
        }
    }

    private fun leavePlayerAt(pose: Viewpoint) {
        val feet = bridge.call {
            val player = client.player ?: return@call null
            if (client.gameMode?.playerMode != GameType.CREATIVE || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return@call null
            player.abilities.flying = true
            player.onUpdateAbilities()
            val y = pose.y - player.eyeHeight
            val (yaw, pitch) = pose.yaw.toFloat() to pose.pitch.toFloat()
            val server = client.singleplayerServer
            if (server != null) {
                val id = player.uuid
                server.execute { server.playerList.getPlayer(id)?.connection?.teleport(pose.x, y, pose.z, yaw, pitch) }
            } else {
                client.connection?.sendCommand(String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", pose.x, y, pose.z, yaw, pitch))
            }
            y
        } ?: return
        // The camera stays put until the player has arrived, or it would jump back for a moment.
        repeat(20) {
            val arrived = bridge.call { client.player?.position()?.distanceToSqr(pose.x, feet, pose.z)?.let { it < 1 } ?: true }
            if (arrived) return
            Thread.sleep(50)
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
