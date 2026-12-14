package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Camera
import io.github.dnlblasco.mcmcp.tools.Frame
import io.github.dnlblasco.mcmcp.tools.ViewCamera
import io.github.dnlblasco.mcmcp.tools.Viewpoint
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiIngameMenu
import net.minecraft.entity.item.EntityArmorStand
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import java.util.Locale
import java.util.concurrent.CompletableFuture

/** An entity that is never added to the world and only exists for the game to render from. */
internal class CameraEntity(world: World) : EntityArmorStand(world) {
    override fun getEyeHeight(): Float = 0f

    fun place(x: Double, y: Double, z: Double, yaw: Float, pitch: Float) {
        setLocationAndAngles(x, y, z, yaw, pitch)
        prevPosX = x
        prevPosY = y
        prevPosZ = z
        lastTickPosX = x
        lastTickPosY = y
        lastTickPosZ = z
        prevRotationYaw = yaw
        prevRotationPitch = pitch
        rotationYawHead = yaw
        prevRotationYawHead = yaw
    }
}

/**
 * Renders the world from the player's position at any angle without turning the player: the view is drawn and
 * read back between two frames, so it is never presented.
 */
class OffscreenCamera(private val client: Minecraft, private val bridge: ClientBridge) : Camera {
    override fun capture(yaw: Double, pitch: Double, height: Int): Frame = bridge.callAsync {
        val player = client.player?.takeIf { client.world != null }
            ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")
        if (Compat.isIconified()) {
            throw ToolException("The Minecraft window is minimized, so nothing is being rendered. Restore it and try again.")
        }
        val eyes = Compat.eyes(client)
        val camera = CameraEntity(client.world)
        camera.place(eyes.x, eyes.y + freeHeight(eyes, height), eyes.z, yaw.toFloat(), pitch.toFloat())
        val options = client.gameSettings
        val fov = options.fovSetting
        val bobbing = options.viewBobbing
        val view = client.renderViewEntity
        val frame = try {
            options.fovSetting = 90f
            options.viewBobbing = false
            client.renderViewEntity = camera
            client.framebuffer.bindFramebuffer(true)
            client.entityRenderer.renderWorld(1f, System.nanoTime())
            Compat.readFrame(client)
        } finally {
            client.renderViewEntity = view ?: player
            options.fovSetting = fov
            options.viewBobbing = bobbing
        }
        CompletableFuture.completedFuture(frame)
    }

    /** How far the camera can rise above the eyes without going through a ceiling. */
    private fun freeHeight(eyes: Vec3d, height: Int): Double {
        if (height == 0) return 0.0
        val hit = client.world.rayTraceBlocks(eyes, Vec3d(eyes.x, eyes.y + height, eyes.z), false, true, false)
            ?: return height.toDouble()
        return (hit.hitVec.y - eyes.y - 0.2).coerceAtLeast(0.0)
    }
}

/**
 * Looks at the world from anywhere on the game's own screen, so the player sees what is being looked at. The camera
 * flies to the viewpoint and takes the picture. A player in creative who may use commands is then left there, flying,
 * so they can watch what gets built next. Otherwise the camera goes back to them.
 */
class BuildCamera(
    private val client: Minecraft,
    private val bridge: ClientBridge,
    private val screen: ScreenCapture,
) : ViewCamera {
    @Synchronized
    override fun capture(viewpoint: Viewpoint): Frame {
        var created: CameraEntity? = null
        val start = bridge.call {
            val player = client.player?.takeIf { client.world != null }
                ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")
            if (Compat.screen(client) is GuiIngameMenu) Compat.setScreen(client, null)
            Compat.screen(client)?.let { throw ToolException("A screen is open (${Names.simple(it.javaClass)}), close it to look at the world.") }
            created = CameraEntity(client.world)
            val eyes = Compat.eyes(client)
            Viewpoint(eyes.x, eyes.y, eyes.z, player.rotationYaw.toDouble(), player.rotationPitch.toDouble())
        }
        val camera = created!!
        try {
            for (step in 1..FLIGHT_STEPS) {
                if (!ControlState.enabled) throw ToolException("Stopped: the player pressed the panic key.")
                val t = step / FLIGHT_STEPS.toDouble()
                move(camera, between(start, viewpoint, t * t * (3 - 2 * t)))
                Thread.sleep(35)
            }
            // Time for the game to build the chunks that have just come into view.
            Thread.sleep(SETTLE_MS)
            val frame = screen.capture(hideHud = true)
            if (ControlState.enabled) leavePlayerAt(viewpoint)
            return frame
        } finally {
            bridge.call { client.player?.let { client.renderViewEntity = it } }
        }
    }

    private fun leavePlayerAt(pose: Viewpoint) {
        val feet = bridge.call {
            val player = client.player ?: return@call null
            if (Compat.gameMode(client) != GameMode.CREATIVE || !Compat.canUseCommands(client)) return@call null
            player.capabilities.isFlying = true
            player.sendPlayerAbilities()
            val y = pose.y - player.getEyeHeight()
            val yaw = pose.yaw.toFloat()
            val pitch = pose.pitch.toFloat()
            val server = client.integratedServer
            if (server != null) {
                val id = player.uniqueID
//#if MC >= 10900
                server.addScheduledTask(Runnable { server.playerList.getPlayerByUUID(id)?.connection?.setPlayerLocation(pose.x, y, pose.z, yaw, pitch) })
//#else
//$$                 server.addScheduledTask(Runnable { server.configurationManager.getPlayerByUUID(id)?.playerNetServerHandler?.setPlayerLocation(pose.x, y, pose.z, yaw, pitch) })
//#endif
            } else {
                runCommand(client, String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", pose.x, y, pose.z, yaw, pitch))
            }
            y
        } ?: return
        // The camera stays put until the player has arrived, or it would jump back for a moment.
        repeat(20) {
            val arrived = bridge.call { client.player?.let { it.getDistanceSq(pose.x, feet, pose.z) < 1 } ?: true }
            if (arrived) return
            Thread.sleep(50)
        }
    }

    private fun move(camera: CameraEntity, pose: Viewpoint) = bridge.call {
        camera.place(pose.x, pose.y, pose.z, pose.yaw.toFloat(), pose.pitch.toFloat())
        if (client.renderViewEntity !== camera) client.renderViewEntity = camera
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
