package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.game.ControlState
import io.github.dnlblasco.mcmcp.game.Names
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.MouseHandler
import net.minecraft.world.phys.Vec3
import net.minecraftforge.client.event.EntityViewRenderEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.TickEvent
import java.util.function.Consumer

/** What the mixins of the mod do elsewhere, for the Forge versions that do not ship Mixin. */
internal object NoMixinHooks {
    private var pauseOnLostFocus: Boolean? = null
    private var fakeGrab = false

    private val mouseGrabbed by lazy { Names.field(MouseHandler::class.java, "mouseGrabbed") }
    private val cameraPosition by lazy { Names.field(Camera::class.java, "position") }

    fun install() {
        val bus = MinecraftForge.EVENT_BUS
        bus.addListener(Consumer<TickEvent.ClientTickEvent> { if (it.phase == TickEvent.Phase.START) tick() })
        bus.addListener(Consumer<EntityViewRenderEvent.CameraSetup> { camera(it) })
    }

    private fun tick() {
        val client = Minecraft.getInstance()
        val options = client.options
        if (ControlState.isControlling) {
            if (pauseOnLostFocus == null) pauseOnLostFocus = options.pauseOnLostFocus
            options.pauseOnLostFocus = false
        } else {
            pauseOnLostFocus?.let {
                options.pauseOnLostFocus = it
                pauseOnLostFocus = null
            }
        }

        val mouse = client.mouseHandler
        when {
            // A held attack only continues while the game believes the mouse is grabbed.
            ControlState.isHoldingAttack -> if (!mouse.isMouseGrabbed) {
                mouseGrabbed.setBoolean(mouse, true)
                fakeGrab = true
            }
            fakeGrab -> {
                mouseGrabbed.setBoolean(mouse, false)
                fakeGrab = false
            }
            ControlState.isActive && mouse.isMouseGrabbed -> mouse.releaseMouse()
        }
    }

    private fun camera(event: EntityViewRenderEvent.CameraSetup) {
        val camera = event.info
        val pose = ControlState.cameraPose
        if (pose != null) {
            event.yaw = pose[3].toFloat()
            event.pitch = pose[4].toFloat()
            cameraPosition.set(camera, Vec3(pose[0], pose[1], pose[2]))
        }
        val height = ControlState.cameraHeight
        if (height != 0.0) cameraPosition.set(camera, camera.position.add(0.0, height, 0.0))
    }
}
