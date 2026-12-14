package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.ClientTimeoutException
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.bridge.TickTask
import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Input
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.GuiIngameMenu
import net.minecraft.client.settings.KeyBinding
import net.minecraft.init.Blocks
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import java.time.Duration
import kotlin.math.atan2
import kotlin.math.hypot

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
        Platform.onTickStart { scheduler.tick() }
    }

    override fun move(direction: String, durationMs: Int, sprint: Boolean, jump: Boolean, sneak: Boolean): JsonObject = run {
        val options = client.gameSettings
        val keys = ArrayList<KeyBinding>()
        keys += when (direction) {
            "forward" -> options.keyBindForward
            "back" -> options.keyBindBack
            "left" -> options.keyBindLeft
            "right" -> options.keyBindRight
            else -> throw ToolException("'direction' must be forward, back, left or right")
        }
        if (sprint) keys += options.keyBindSprint
        if (jump) keys += options.keyBindJump
        if (sneak) keys += options.keyBindSneak
        object : KeyTask(ticks(durationMs)) {
            lateinit var start: JsonObject

            override fun press(player: EntityPlayerSP) {
                start = position(player)
            }

            override fun hold() = keys.forEach { KeyBinding.setKeyBindState(it.key, true) }

            override fun release() = keys.forEach { KeyBinding.setKeyBindState(it.key, false) }

            override fun result(player: EntityPlayerSP) = JsonObject().apply {
                add("from", start)
                add("to", position(player))
            }
        }
    }

    override fun click(button: String, holdMs: Int): JsonObject = run {
        val options = client.gameSettings
        val mapping = when (button) {
            "left" -> options.keyBindAttack
            "right" -> options.keyBindUseItem
            "middle" -> options.keyBindPickBlock
            else -> throw ToolException("'button' must be left, right or middle")
        }
        val key = boundKey(mapping)
        object : KeyTask(ticks(holdMs).coerceAtLeast(1)) {
            var block: BlockPos? = null
            lateinit var before: JsonObject

            override fun press(player: EntityPlayerSP) {
                before = target()
                block = client.objectMouseOver?.takeIf { it.type == RayTraceResult.Type.BLOCK }?.blockPos
                ControlState.isHoldingAttack = mapping === options.keyBindAttack
                KeyBinding.onTick(key)
            }

            override fun hold() = KeyBinding.setKeyBindState(key, true)

            override fun release() {
                KeyBinding.setKeyBindState(key, false)
                ControlState.isHoldingAttack = false
            }

            private fun gone(pos: BlockPos) = client.world?.getBlockState(pos)?.block === Blocks.AIR

            // Stop as soon as the block is gone, instead of starting on whatever is behind it.
            override fun isDone() = mapping === options.keyBindAttack && block?.let(::gone) == true

            override fun result(player: EntityPlayerSP) = JsonObject().apply {
                add("target_before", before)
                add("target_after", target())
                if (mapping === options.keyBindAttack) block?.let { addProperty("block_broken", gone(it)) }
            }
        }
    }

    override fun pressKey(action: String?, keyName: String?, holdMs: Int): JsonObject =
        if (action == null && keyName == ESCAPE_KEY) openGameMenu() else pressBoundKey(action, keyName, holdMs)

    /** Escape is handled by the game itself and has no key mapping. */
    private fun openGameMenu(): JsonObject = bridge.call {
        requirePlayer()
        requireNoScreen()
        client.displayInGameMenu()
        JsonObject().apply { addProperty("screen", Compat.screen(client)?.let { Names.simple(it.javaClass) }) }
    }

    private fun pressBoundKey(action: String?, keyName: String?, holdMs: Int): JsonObject = run {
        val key = when {
            action != null && keyName == null -> boundKey(
                client.gameSettings.keyBindings.find { it.keyDescription == action }
                    ?: throw ToolException("Unknown action '$action'. Examples: key.jump, key.drop, key.inventory, key.swapHands."),
            )
            keyName != null && action == null -> Keys.code(keyName)
                ?: throw ToolException("Unknown key '$keyName'. Examples: key.keyboard.e, key.keyboard.space, key.mouse.left.")
            else -> throw ToolException("Pass exactly one of 'action' or 'key'")
        }
        val bound = client.gameSettings.keyBindings.filter { it.key == key }
        if (bound.isEmpty()) throw ToolException("No game action is bound to that key.")
        object : KeyTask(ticks(holdMs).coerceAtLeast(1)) {
            override fun press(player: EntityPlayerSP) {
                ControlState.isHoldingAttack = client.gameSettings.keyBindAttack in bound
                KeyBinding.onTick(key)
            }

            override fun hold() = KeyBinding.setKeyBindState(key, true)

            override fun release() {
                KeyBinding.setKeyBindState(key, false)
                ControlState.isHoldingAttack = false
            }

            override fun result(player: EntityPlayerSP) = JsonObject().apply {
                add("actions", JsonArray().apply { bound.forEach { add(it.keyDescription) } })
                addProperty("screen", Compat.screen(client)?.let { Names.simple(it.javaClass) })
            }
        }
    }

    override fun look(yaw: Double, pitch: Double, relative: Boolean): JsonObject = turn { player ->
        val baseYaw = if (relative) player.rotationYaw.toDouble() else 0.0
        val basePitch = if (relative) player.rotationPitch.toDouble() else 0.0
        (baseYaw + yaw) to (basePitch + pitch)
    }

    override fun lookAt(x: Double, y: Double, z: Double): JsonObject = turn { anglesTo(Vec3d(x, y, z)) }

    override fun lookAtEntity(id: Int): JsonObject = turn {
        val entity = client.world?.getEntityByID(id)
            ?: throw ToolException("There is no entity with id $id nearby. Call world_look to list them.")
        val box = entity.boundingBox
        anglesTo(Vec3d((box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2))
    }

    override fun selectHotbar(slot: Int): JsonObject = bridge.call {
        val player = requirePlayer()
        player.inventory.currentItem = slot
        val stack = player.inventory.getCurrentItem()
        JsonObject().apply {
            addProperty("slot", slot)
            addProperty("item", if (stack.isEmpty) null else stack.displayName.string)
            addProperty("count", stack.count)
        }
    }

    override fun releaseAll(): JsonObject = bridge.call {
        val cancelled = scheduler.cancel("Cancelled by release_all.")
        KeyBinding.unPressAllKeys()
        ControlState.isHoldingAttack = false
        JsonObject().apply { addProperty("cancelled_action", cancelled) }
    }

    private fun boundKey(mapping: KeyBinding): net.minecraft.client.util.InputMappings.Input {
        if (mapping.isInvalid) throw ToolException("The action '${mapping.keyDescription}' has no key bound to it in the game controls.")
        return mapping.key
    }

    private fun anglesTo(point: Vec3d): Pair<Double, Double> {
        val eyes = Compat.eyes(client)
        val (x, y, z) = Triple(point.x - eyes.x, point.y - eyes.y, point.z - eyes.z)
        return Math.toDegrees(atan2(-x, z)) to Math.toDegrees(-atan2(y, hypot(x, z)))
    }

    private fun turn(angles: (EntityPlayerSP) -> Pair<Double, Double>): JsonObject = run {
        object : TickTask<JsonObject> {
            var ticks = 0

            override fun tick(): JsonObject? {
                val player = requirePlayer()
                if (ticks == 0) {
                    val (yaw, pitch) = angles(player)
                    player.rotationYaw = yaw.toFloat()
                    player.rotationPitch = pitch.coerceIn(-90.0, 90.0).toFloat()
                }
                // The crosshair target is recomputed by the game, so report it a couple of ticks later.
                if (ticks++ < 2) return null
                return JsonObject().apply {
                    addProperty("yaw", player.rotationYaw)
                    addProperty("pitch", player.rotationPitch)
                    add("target", target())
                }
            }
        }
    }

    /** Holds some keys for a number of ticks, then releases them and waits for the game to react. */
    private abstract inner class KeyTask(private val holdTicks: Int) : TickTask<JsonObject> {
        private var elapsed = 0
        private var releasedAt = -1

        abstract fun press(player: EntityPlayerSP)
        abstract fun hold()
        abstract fun release()
        abstract fun result(player: EntityPlayerSP): JsonObject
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
            if (Compat.screen(client) is GuiIngameMenu) Compat.setScreen(client, null)
            requireNoScreen()
            scheduler.start(create())
        }
    } catch (e: ClientTimeoutException) {
        Compat.execute(client) { scheduler.cancel("Cancelled: the action took too long.") }
        throw e
    }

    private fun requirePlayer(): EntityPlayerSP = client.player?.takeIf { client.world != null }
        ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

    private fun requireNoScreen() {
        Compat.screen(client)?.let {
            throw ToolException("A screen is open (${Names.simple(it.javaClass)}), so the player cannot act in the world until it is closed.")
        }
    }

    private fun target(): JsonObject = readSurroundings(client, 0).getAsJsonObject("target")

    private fun position(player: EntityPlayerSP) = JsonObject().apply {
        addProperty("x", Math.round(player.posX * 100) / 100.0)
        addProperty("y", Math.round(player.posY * 100) / 100.0)
        addProperty("z", Math.round(player.posZ * 100) / 100.0)
    }

    private companion object {
        const val ESCAPE_KEY = "key.keyboard.escape"
        val MAX_ACTION_TIME: Duration = Duration.ofSeconds(45)
    }
}
