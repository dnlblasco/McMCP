package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.ClientTimeoutException
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.bridge.TickTask
import io.github.dnlblasco.mcmcp.game.path.Cell
import io.github.dnlblasco.mcmcp.game.path.Goal
import io.github.dnlblasco.mcmcp.game.path.Material
import io.github.dnlblasco.mcmcp.game.path.PathSearch
import io.github.dnlblasco.mcmcp.game.path.Terrain
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.block.Blocks

private const val NODES_PER_TICK = 1500
private const val STUCK_TICKS = 40
private const val MAX_REPLANS = 8

/** Walks the player to a destination, finding the way around obstacles. */
class Navigator(
    private val client: Minecraft,
    private val bridge: ClientBridge,
    private val scheduler: TaskScheduler,
) {
    /** Blocks until the walk is over. Must not be called from the client thread. */
    fun goTo(x: Int, y: Int?, z: Int, range: Int, timeoutSeconds: Int): JsonObject = try {
        bridge.callAsync(Duration.ofSeconds(timeoutSeconds + 10L)) {
            requirePlayer()
            if (Compat.screen(client) is PauseScreen) Compat.setScreen(client, null)
            requireNoScreen()
            scheduler.start(Walk(Goal(x, y, z, range), timeoutSeconds * 20))
        }
    } catch (e: ClientTimeoutException) {
        client.execute { scheduler.cancel("Cancelled: the walk took too long.") }
        throw e
    }

    private fun requirePlayer(): LocalPlayer = client.player?.takeIf { client.level != null }
        ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

    private fun requireNoScreen() {
        Compat.screen(client)?.let {
            throw ToolException("A screen is open (${Names.simple(it.javaClass)}), so the player cannot act in the world until it is closed.")
        }
    }

    private inner class Walk(private val goal: Goal, private val timeoutTicks: Int) : TickTask<JsonObject> {
        private var search: PathSearch? = null
        private var path: List<Cell> = emptyList()
        private var index = 0
        private var ticks = 0
        private var progressAt = 0
        private var replans = 0
        private var startHealth = -1f

        override fun tick(): JsonObject? {
            val player = requirePlayer()
            val level = client.level!!
            if (startHealth < 0) startHealth = player.health
            ticks++
            Compat.screen(client)?.let { return result(player, "a screen opened (${Names.simple(it.javaClass)})") }
            if (player.health < startHealth - 0.5f) return result(player, "the player took damage")
            if (ticks > timeoutTicks) return result(player, "timeout, call goto again to keep going")

            val running = search
            if (running == null && index >= path.size) {
                val here = feet(player)
                if (goal.isReached(here)) return result(player, null)
                // Wait until the player has landed, so the search starts from a cell it can stand in.
                if (!player.onGround() && ticks - progressAt < STUCK_TICKS) return null
                if (replans++ >= MAX_REPLANS) return result(player, "no way to get closer on foot")
                release()
                search = PathSearch(terrainOf(level), here, goal)
                return null
            }
            if (running != null) {
                if (!running.advance(NODES_PER_TICK)) return null
                search = null
                path = running.path
                index = 0
                progressAt = ticks
                if (path.isEmpty()) {
                    return result(player, if (running.complete) null else "no way to get closer on foot")
                }
                return null
            }

            val next = path[index]
            val dx = next.x + 0.5 - player.x
            val dz = next.z + 0.5 - player.z
            val distance = hypot(dx, dz)
            val last = index == path.lastIndex
            if (distance < (if (last) 0.25 else 0.4) && player.y > next.y - 0.6 && player.y < next.y + 0.9) {
                index++
                progressAt = ticks
                if (index >= path.size) release()
                return null
            }
            if (ticks - progressAt > STUCK_TICKS) {
                path = emptyList()
                index = 0
                progressAt = ticks
                release()
                return null
            }

            player.yRot = Math.toDegrees(atan2(-dx, dz)).toFloat()
            player.xRot = 15f
            val options = client.options
            // Slow down by tapping forward when arriving, to avoid overshooting.
            options.keyUp.isDown = !last || distance > 0.7 || ticks % 3 == 0
            options.keyJump.isDown = next.y > player.y + 0.5 && distance < 1.4
            return null
        }

        override fun cleanup() = release()

        private fun release() {
            client.options.keyUp.isDown = false
            client.options.keyJump.isDown = false
        }

        private fun result(player: LocalPlayer, problem: String?) = JsonObject().apply {
            addProperty("arrived", problem == null)
            problem?.let { addProperty("reason", it) }
            add("position", JsonObject().apply {
                addProperty("x", Math.round(player.x * 100) / 100.0)
                addProperty("y", Math.round(player.y * 100) / 100.0)
                addProperty("z", Math.round(player.z * 100) / 100.0)
            })
            addProperty("health", player.health)
            addProperty("seconds", ticks / 20.0)
        }
    }

    private fun feet(player: LocalPlayer) =
        Cell(floor(player.x).toInt(), floor(player.y + 0.2).toInt(), floor(player.z).toInt())

    private fun terrainOf(level: ClientLevel): Terrain {
        val pos = BlockPos.MutableBlockPos()
        return Terrain { x, y, z ->
            pos.set(x, y, z)
            if (!level.hasChunk(x shr 4, z shr 4) || level.isOutsideBuildHeight(y)) return@Terrain Material.BLOCKED
            val state = level.getBlockState(pos)
            val fluid = state.fluidState
            when {
                !fluid.isEmpty || fluid.`is`(FluidTags.LAVA) -> Material.BLOCKED
                state.`is`(BlockTags.FIRE) || state.`is`(BlockTags.CAMPFIRES) || state.`is`(Blocks.CACTUS) ||
                    state.`is`(Blocks.MAGMA_BLOCK) || state.`is`(Blocks.SWEET_BERRY_BUSH) || state.`is`(Blocks.POWDER_SNOW) -> Material.BLOCKED
                state.`is`(BlockTags.FENCES) || state.`is`(BlockTags.WALLS) || state.`is`(BlockTags.FENCE_GATES) -> Material.BLOCKED
                else -> {
                    val shape = state.getCollisionShape(level, pos)
                    // Carpets and thin snow are walked over.
                    if (shape.isEmpty || shape.max(Direction.Axis.Y) <= 0.2) Material.OPEN else Material.SOLID
                }
            }
        }
    }
}
