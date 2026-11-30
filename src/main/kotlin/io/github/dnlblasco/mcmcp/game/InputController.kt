package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.tools.Input
import com.google.gson.JsonObject
import com.mojang.blaze3d.platform.InputConstants
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.ClientTimeoutException
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.bridge.TickTask
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import kotlin.math.atan2
import kotlin.math.hypot
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

private const val MS_PER_TICK = 50

/** Ticks to wait before pressing anything, so that the game has settled after closing the pause menu. */
private const val SETTLE_TICKS = 3

private fun ticks(milliseconds: Int) = (milliseconds + MS_PER_TICK - 1) / MS_PER_TICK

/**
 * Drives the player through the game's own key mappings. Public methods block until the action is over and
 * must not be called from the client thread.
 */
class InputController(
    private val client: Minecraft,
    private val bridge: ClientBridge,
    private val scheduler: TaskScheduler,
) : Input {
    init {
        ClientTickEvents.START_CLIENT_TICK.register { scheduler.tick() }
    }

    override fun move(direction: String, durationMs: Int, sprint: Boolean, jump: Boolean, sneak: Boolean): JsonObject = run {
        val options = client.options
        val keys = buildList {
            add(
                when (direction) {
                    "forward" -> options.keyUp
                    "back" -> options.keyDown
                    "left" -> options.keyLeft
                    "right" -> options.keyRight
                    else -> throw ToolException("'direction' must be forward, back, left or right")
                },
            )
            if (sprint) add(options.keySprint)
            if (jump) add(options.keyJump)
            if (sneak) add(options.keyShift)
        }
        object : KeyTask(ticks(durationMs)) {
            lateinit var start: JsonObject
            override fun press(player: LocalPlayer) {
                start = position(player)
            }

            override fun hold() = keys.forEach { it.isDown = true }
            override fun release() = keys.forEach { it.isDown = false }
            override fun result(player: LocalPlayer) = JsonObject().apply {
                add("from", start)
                add("to", position(player))
            }
        }
    }

    override fun click(button: String, holdMs: Int): JsonObject = run {
        val options = client.options
        val mapping = when (button) {
            "left" -> options.keyAttack
            "right" -> options.keyUse
            "middle" -> options.keyPickItem
            else -> throw ToolException("'button' must be left, right or middle")
        }
        val key = boundKey(mapping)
        object : KeyTask(ticks(holdMs).coerceAtLeast(1)) {
            var block: BlockPos? = null
            lateinit var before: JsonObject

            override fun press(player: LocalPlayer) {
                before = target()
                block = (client.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }?.blockPos
                ControlState.isHoldingAttack = mapping === options.keyAttack
                KeyMapping.click(key)
            }

            override fun hold() {
                mapping.isDown = true
            }

            override fun release() {
                mapping.isDown = false
                ControlState.isHoldingAttack = false
            }

            // Stop as soon as the block is gone, instead of starting on whatever is behind it.
            override fun isDone() = mapping === options.keyAttack &&
                block?.let { client.level?.getBlockState(it)?.isAir } == true

            override fun result(player: LocalPlayer) = JsonObject().apply {
                add("target_before", before)
                add("target_after", target())
                if (mapping === options.keyAttack) {
                    block?.let { addProperty("block_broken", client.level?.getBlockState(it)?.isAir == true) }
                }
            }
        }
    }

    override fun pressKey(action: String?, keyName: String?, holdMs: Int): JsonObject =
        if (action == null && keyName == ESCAPE_KEY) openGameMenu() else pressBoundKey(action, keyName, holdMs)

    /** Escape is handled by the game itself and has no key mapping. */
    private fun openGameMenu(): JsonObject = bridge.call {
        requirePlayer()
        requireNoScreen()
        Compat.openPauseMenu(client)
        JsonObject().apply { addProperty("screen", Compat.screen(client)?.let { Names.simple(it.javaClass) }) }
    }

    private fun pressBoundKey(action: String?, keyName: String?, holdMs: Int): JsonObject = run {
        val key = when {
            action != null && keyName == null -> boundKey(
                client.options.keyMappings.find { it.name == action }
                    ?: throw ToolException("Unknown action '$action'. Examples: key.jump, key.drop, key.inventory, key.swapOffhand."),
            )
            keyName != null && action == null -> try {
                InputConstants.getKey(keyName)
            } catch (e: IllegalArgumentException) {
                throw ToolException("Unknown key '$keyName'. Examples: key.keyboard.e, key.keyboard.space, key.mouse.left.")
            }
            else -> throw ToolException("Pass exactly one of 'action' or 'key'")
        }
        val bound = client.options.keyMappings.filter { !it.isUnbound && KeyMappingHelper.getBoundKeyOf(it) == key }
        if (bound.isEmpty()) throw ToolException("No game action is bound to that key.")
        object : KeyTask(ticks(holdMs).coerceAtLeast(1)) {
            override fun press(player: LocalPlayer) {
                ControlState.isHoldingAttack = client.options.keyAttack in bound
                KeyMapping.click(key)
            }

            override fun hold() = KeyMapping.set(key, true)
            override fun release() {
                KeyMapping.set(key, false)
                ControlState.isHoldingAttack = false
            }

            override fun result(player: LocalPlayer) = JsonObject().apply {
                add("actions", com.google.gson.JsonArray().apply { bound.forEach { add(it.name) } })
                addProperty("screen", Compat.screen(client)?.let { Names.simple(it.javaClass) })
            }
        }
    }

    override fun look(yaw: Double, pitch: Double, relative: Boolean): JsonObject = turn { player ->
        val baseYaw = if (relative) player.yRot.toDouble() else 0.0
        val basePitch = if (relative) player.xRot.toDouble() else 0.0
        (baseYaw + yaw) to (basePitch + pitch)
    }

    override fun lookAt(x: Double, y: Double, z: Double): JsonObject = turn { player -> anglesTo(player, Vec3(x, y, z)) }

    override fun lookAtEntity(id: Int): JsonObject = turn { player ->
        val entity = client.level?.getEntity(id)
            ?: throw ToolException("There is no entity with id $id nearby. Call world_look to list them.")
        anglesTo(player, entity.boundingBox.center)
    }

    override fun selectHotbar(slot: Int): JsonObject = bridge.call {
        val player = requirePlayer()
        Compat.selectSlot(player.inventory, slot)
        val stack = Compat.selectedItem(player.inventory)
        JsonObject().apply {
            addProperty("slot", slot)
            addProperty("item", if (stack.isEmpty) null else stack.hoverName.string)
            addProperty("count", stack.count)
        }
    }

    override fun releaseAll(): JsonObject = bridge.call {
        val cancelled = scheduler.cancel("Cancelled by release_all.")
        KeyMapping.releaseAll()
        ControlState.isHoldingAttack = false
        JsonObject().apply { addProperty("cancelled_action", cancelled) }
    }

    private fun boundKey(mapping: KeyMapping): InputConstants.Key {
        if (mapping.isUnbound) throw ToolException("The action '${mapping.name}' has no key bound to it in the game controls.")
        return KeyMappingHelper.getBoundKeyOf(mapping)
    }

    private fun anglesTo(player: LocalPlayer, point: Vec3): Pair<Double, Double> {
        val delta = point.subtract(player.eyePosition)
        val yaw = Math.toDegrees(atan2(-delta.x, delta.z))
        val pitch = Math.toDegrees(-atan2(delta.y, hypot(delta.x, delta.z)))
        return yaw to pitch
    }

    private fun turn(angles: (LocalPlayer) -> Pair<Double, Double>): JsonObject = run {
        object : TickTask<JsonObject> {
            var ticks = 0
            override fun tick(): JsonObject? {
                val player = requirePlayer()
                if (ticks == 0) {
                    val (yaw, pitch) = angles(player)
                    player.yRot = yaw.toFloat()
                    player.xRot = pitch.coerceIn(-90.0, 90.0).toFloat()
                }
                // The crosshair target is recomputed by the game, so report it a couple of ticks later.
                if (ticks++ < 2) return null
                return JsonObject().apply {
                    addProperty("yaw", player.yRot)
                    addProperty("pitch", player.xRot)
                    add("target", target())
                }
            }
        }
    }

    /** Holds some keys for a number of ticks, then releases them and waits for the game to react. */
    private abstract inner class KeyTask(private val holdTicks: Int) : TickTask<JsonObject> {
        private var elapsed = 0
        private var releasedAt = -1

        abstract fun press(player: LocalPlayer)
        abstract fun hold()
        abstract fun release()
        abstract fun result(player: LocalPlayer): JsonObject
        open fun isDone() = false

        final override fun tick(): JsonObject? {
            val player = requirePlayer()
            val now = elapsed++
            if (now < SETTLE_TICKS) return null
            if (releasedAt >= 0) return if (now - releasedAt >= SETTLE_TICKS) result(player) else null

            if (now == SETTLE_TICKS) {
                requireNoScreen()
                press(player)
            }
            // A screen opening mid-action (inventory, death) ends the input.
            if (now - SETTLE_TICKS >= holdTicks || Compat.screen(client) != null || (now > SETTLE_TICKS && isDone())) {
                release()
                releasedAt = now
            } else {
                hold()
            }
            return null
        }

        final override fun cleanup() {
            if (elapsed > SETTLE_TICKS && releasedAt < 0) release()
        }
    }

    private fun run(create: () -> TickTask<JsonObject>): JsonObject = try {
        bridge.callAsync(MAX_ACTION_TIME) {
            requirePlayer()
            if (Compat.screen(client) is PauseScreen) Compat.setScreen(client, null)
            requireNoScreen()
            scheduler.start(create())
        }
    } catch (e: ClientTimeoutException) {
        client.execute { scheduler.cancel("Cancelled: the action took too long.") }
        throw e
    }

    private fun requirePlayer(): LocalPlayer = client.player?.takeIf { client.level != null }
        ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

    private fun requireNoScreen() {
        Compat.screen(client)?.let {
            throw ToolException("A screen is open (${Names.simple(it.javaClass)}), so the player cannot act in the world until it is closed.")
        }
    }

    private fun target(): JsonObject = readSurroundings(client, 0).getAsJsonObject("target")

    private fun position(player: LocalPlayer) = JsonObject().apply {
        addProperty("x", Math.round(player.x * 100) / 100.0)
        addProperty("y", Math.round(player.y * 100) / 100.0)
        addProperty("z", Math.round(player.z * 100) / 100.0)
    }

    private companion object {
        const val ESCAPE_KEY = "key.keyboard.escape"
        val MAX_ACTION_TIME: Duration = Duration.ofSeconds(45)
    }
}
