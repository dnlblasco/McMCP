package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.ClientTimeoutException
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.bridge.TickTask
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.game.path.Cell
import io.github.dnlblasco.mcmcp.game.path.Goal
import io.github.dnlblasco.mcmcp.game.path.Material
import io.github.dnlblasco.mcmcp.game.path.PathSearch
import io.github.dnlblasco.mcmcp.game.path.Terrain
import io.github.dnlblasco.mcmcp.tools.Terrain2D
import net.minecraft.block.Block
import net.minecraft.block.BlockFence
import net.minecraft.block.BlockFenceGate
import net.minecraft.block.BlockWall
import net.minecraft.block.material.Material as BlockMaterial
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.GuiIngameMenu
import net.minecraft.client.multiplayer.WorldClient
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.init.Blocks
import net.minecraft.item.ItemStack
//#if MC >= 10900
import net.minecraft.potion.Potion
//#else
//$$ 
//#endif
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import java.time.Duration
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sqrt

// Unless said otherwise, functions here must be called on the client thread.

private const val MAX_ENTITIES = 50
private const val MAX_VISIBILITY_CHECKS = 1500

private fun Minecraft.requirePlayer(): EntityPlayerSP = player?.takeIf { world != null }
    ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")

private fun Double.rounded() = (this * 100).roundToLong() / 100.0

private fun Float.rounded() = toDouble().rounded()

private fun JsonObject.addPosition(entity: Entity) = add("position", JsonObject().apply {
    addProperty("x", entity.posX.rounded())
    addProperty("y", entity.posY.rounded())
    addProperty("z", entity.posZ.rounded())
})

private fun idOf(block: Block): String = Block.REGISTRY.getNameForObject(block).toString()

fun readPlayer(client: Minecraft): JsonObject {
    val player = client.requirePlayer()
    return JsonObject().apply {
        addProperty("name", player.name)
        addPosition(player)
        addProperty("yaw", player.rotationYaw.rounded())
        addProperty("pitch", player.rotationPitch.rounded())
        addProperty("on_ground", player.onGround)
//#if MC >= 10900
        addProperty("dimension", "minecraft:" + client.world.provider.dimensionType.getName())
//#else
//$$         addProperty("dimension", "minecraft:" + client.world.provider.dimensionName.lowercase().replace(' ', '_'))
//#endif
        Compat.gameMode(client)?.let { addProperty("game_mode", it.name.lowercase()) }
        addProperty("health", player.health.rounded())
        addProperty("max_health", player.maxHealth.rounded())
        addProperty("armor", player.totalArmorValue)
        addProperty("food", player.foodStats.foodLevel)
        addProperty("saturation", player.foodStats.saturationLevel.rounded())
        add("effects", JsonArray().apply {
            @Suppress("UNCHECKED_CAST")
            (player.activePotionEffects as Collection<net.minecraft.potion.PotionEffect>).forEach { effect ->
                add(JsonObject().apply {
//#if MC >= 10900
                    addProperty("id", Potion.REGISTRY.getNameForObject(effect.potion).toString())
//#else
//$$                     addProperty("id", effect.effectName)
//#endif
                    addProperty("level", effect.amplifier + 1)
                    addProperty("seconds_left", effect.duration / 20)
                })
            }
        })
    }
}

internal fun describeStack(maybeStack: ItemStack?) = JsonObject().apply {
    val stack = maybeStack!!
    addProperty("id", Compat.id(stack))
    addProperty("name", stack.displayName)
    addProperty("count", stack.count)
    if (stack.metadata != 0) addProperty("data", stack.metadata)
//#if MC >= 11200
    stack.tagCompound?.takeUnless { it.isEmpty }?.let { addProperty("nbt", it.toString()) }
//#else
//$$     stack.tagCompound?.takeUnless { it.hasNoTags() }?.let { addProperty("nbt", it.toString()) }
//#endif
}

private fun slotKind(slot: Int) = when (slot) {
    in 0..8 -> "hotbar"
    in 9..35 -> "main"
    36 -> "feet"
    37 -> "legs"
    38 -> "chest"
    39 -> "head"
    40 -> "offhand"
    else -> "other"
}

fun readInventory(client: Minecraft): JsonObject {
    val inventory = client.requirePlayer().inventory
    return JsonObject().apply {
        addProperty("selected_slot", inventory.currentItem)
        add("slots", JsonArray().apply {
            for (slot in 0 until inventory.sizeInventory) {
                val stack = inventory.getStackInSlot(slot)
                if (stack.isEmpty) continue
                add(describeStack(stack).apply {
                    addProperty("slot", slot)
                    addProperty("kind", slotKind(slot))
                })
            }
        })
    }
}

private fun describeEntity(entity: Entity, player: EntityPlayerSP) = JsonObject().apply {
    addProperty("entity_id", entity.entityId)
//#if MC >= 11100
    addProperty("type", EntityList.getKey(entity)?.toString() ?: "minecraft:player")
//#else
//$$     addProperty("type", EntityList.getEntityString(entity) ?: "minecraft:player")
//#endif
    addProperty("name", entity.name)
    addPosition(entity)
//#if MC >= 11200
    addProperty("distance", player.getDistance(entity).rounded())
//#else
//$$     addProperty("distance", player.getDistanceToEntity(entity).rounded())
//#endif
}

fun readSurroundings(client: Minecraft, radius: Int): JsonObject {
    val player = client.requirePlayer()
    val world = client.world
    return JsonObject().apply {
        add("target", JsonObject().apply {
            val hit = client.objectMouseOver
            when (hit?.typeOfHit) {
                RayTraceResult.Type.ENTITY -> {
                    addProperty("kind", "entity")
                    add("entity", describeEntity(hit.entityHit, player))
                }
                RayTraceResult.Type.BLOCK -> {
                    addProperty("kind", "block")
                    addProperty("id", idOf(world.getBlockState(hit.blockPos).block))
                    addProperty("x", hit.blockPos.x)
                    addProperty("y", hit.blockPos.y)
                    addProperty("z", hit.blockPos.z)
                    addProperty("face", hit.sideHit.name.lowercase())
                    addProperty("distance", hit.hitVec.distanceTo(Compat.eyes(client)).rounded())
                }
                else -> addProperty("kind", "none")
            }
        })
        @Suppress("UNCHECKED_CAST")
        val nearby = (world.loadedEntityList as List<Entity>)
//#if MC >= 11200
            .filter { it !== player && player.getDistance(it) <= radius }
            .sortedBy { player.getDistance(it) }
//#else
//$$             .filter { it !== player && player.getDistanceToEntity(it) <= radius }
//$$             .sortedBy { player.getDistanceToEntity(it) }
//#endif
        addProperty("entities_in_radius", nearby.size)
        add("entities", JsonArray().apply {
            nearby.take(MAX_ENTITIES).forEach { add(describeEntity(it, player)) }
        })
    }
}

private fun isLoaded(world: WorldClient, chunkX: Int, chunkZ: Int) = world.chunkProvider.getLoadedChunk(chunkX, chunkZ) != null

/** Finds the loaded blocks nearest to the player that match [query]. */
fun findBlocks(client: Minecraft, query: String, radius: Int, limit: Int, visibleOnly: Boolean): JsonObject {
    client.requirePlayer()
    val world = client.world
    if (query.startsWith("#")) throw ToolException("This version of Minecraft has no block tags. Pass a block id, such as minecraft:log.")
    val id = if (':' in query) query else "minecraft:$query"
    val block = Block.getBlockFromName(id)
        ?: throw ToolException("There is no block '$id'. This version of Minecraft uses the old ids, such as minecraft:log or minecraft:planks.")
    val eye = Compat.eyes(client)
    val center = BlockPos(client.player)

    class Found(val pos: BlockPos, val distance: Double)

    val found = mutableListOf<Found>()
    for (cx in (center.x - radius shr 4)..(center.x + radius shr 4)) {
        for (cz in (center.z - radius shr 4)..(center.z + radius shr 4)) {
            val chunk = world.chunkProvider.getLoadedChunk(cx, cz) ?: continue
            chunk.blockStorageArray.forEachIndexed { index, section ->
                val bottom = index shl 4
                if (section == null || section.isEmpty || bottom > center.y + radius || bottom + 15 < center.y - radius) return@forEachIndexed
                for (x in 0..15) for (y in 0..15) for (z in 0..15) {
                    if (section.get(x, y, z).block !== block) continue
                    val pos = BlockPos((cx shl 4) + x, bottom + y, (cz shl 4) + z)
                    val dx = pos.x + 0.5 - eye.x
                    val dy = pos.y + 0.5 - eye.y
                    val dz = pos.z + 0.5 - eye.z
                    val distance = sqrt(dx * dx + dy * dy + dz * dz)
                    if (distance <= radius) found += Found(pos, distance)
                }
            }
        }
    }
    found.sortBy { it.distance }
    fun isVisible(pos: BlockPos): Boolean {
        val middle = Vec3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
        val points = listOf(middle) + EnumFacing.values().map {
//#if MC >= 11200
            Vec3d(middle.x + it.xOffset * 0.45, middle.y + it.yOffset * 0.45, middle.z + it.zOffset * 0.45)
//#else
//$$             Vec3d(middle.x + it.frontOffsetX * 0.45, middle.y + it.frontOffsetY * 0.45, middle.z + it.frontOffsetZ * 0.45)
//#endif
        }
        return points.any { point ->
            val hit = world.rayTraceBlocks(eye, point, false, true, false)
            hit == null || hit.blockPos == pos
        }
    }
    val selected = if (visibleOnly) {
        found.asSequence().take(MAX_VISIBILITY_CHECKS).filter { isVisible(it.pos) }.take(limit).toList()
    } else {
        found.take(limit)
    }
    return JsonObject().apply {
        add("blocks", JsonArray().apply {
            selected.forEach {
                add(JsonObject().apply {
                    addProperty("id", idOf(block))
                    addProperty("x", it.pos.x)
                    addProperty("y", it.pos.y)
                    addProperty("z", it.pos.z)
                    addProperty("distance", floor(it.distance * 10) / 10)
                })
            }
        })
        addProperty("visible_only", visibleOnly)
    }
}

/** Samples the surface around the player for the map. */
fun readTerrain(client: Minecraft, radius: Int): Terrain2D {
    val player = client.requirePlayer()
    val world = client.world
    val size = radius * 2 + 1
    val minX = floor(player.posX).toInt() - radius
    val minZ = floor(player.posZ).toInt() - radius
    val colors = arrayOfNulls<Int>(size * size)
    val heights = IntArray(size * size)
    for (row in 0 until size) for (column in 0 until size) {
        val x = minX + column
        val z = minZ + row
        if (!isLoaded(world, x shr 4, z shr 4)) continue
        var y = world.getHeight(BlockPos(x, 0, z)).y
        var color = 0
        // Glass and similar blocks have no map color: show what is below them.
        while (y >= 0) {
            val pos = BlockPos(x, y, z)
            val state: IBlockState = world.getBlockState(pos)
            if (state.block !== Blocks.AIR) {
//#if MC >= 11200
                color = state.getMapColor(world, pos).colorValue
//#else
//$$                 color = state.mapColor.colorValue
//#endif
                if (color != 0) break
            }
            y--
        }
        if (color == 0) continue
        colors[row * size + column] = color
        heights[row * size + column] = y
    }
    return Terrain2D(minX, minZ, size, colors, heights, player.posX, player.posY, player.posZ, player.rotationYaw.toDouble())
}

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
            client.requirePlayer()
            if (Compat.screen(client) is GuiIngameMenu) Compat.setScreen(client, null)
            Compat.screen(client)?.let {
                throw ToolException("A screen is open (${Names.simple(it.javaClass)}), so the player cannot act in the world until it is closed.")
            }
            scheduler.start(Walk(Goal(x, y, z, range), timeoutSeconds * 20))
        }
    } catch (e: ClientTimeoutException) {
        Compat.execute(client) { scheduler.cancel("Cancelled: the walk took too long.") }
        throw e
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
            val player = client.requirePlayer()
            if (startHealth < 0) startHealth = player.health
            ticks++
            Compat.screen(client)?.let { return result(player, "a screen opened (${Names.simple(it.javaClass)})") }
            if (player.health < startHealth - 0.5f) return result(player, "the player took damage")
            if (ticks > timeoutTicks) return result(player, "timeout, call goto again to keep going")

            val running = search
            if (running == null && index >= path.size) {
                val here = Cell(floor(player.posX).toInt(), floor(player.posY + 0.2).toInt(), floor(player.posZ).toInt())
                if (goal.isReached(here)) return result(player, null)
                // Wait until the player has landed, so the search starts from a cell it can stand in.
                if (!player.onGround && ticks - progressAt < STUCK_TICKS) return null
                if (replans++ >= MAX_REPLANS) return result(player, "no way to get closer on foot")
                release()
                search = PathSearch(terrainOf(client.world), here, goal)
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
            val dx = next.x + 0.5 - player.posX
            val dz = next.z + 0.5 - player.posZ
            val distance = hypot(dx, dz)
            val last = index == path.lastIndex
            if (distance < (if (last) 0.25 else 0.4) && player.posY > next.y - 0.6 && player.posY < next.y + 0.9) {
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
            player.rotationYaw = Math.toDegrees(atan2(-dx, dz)).toFloat()
            player.rotationPitch = 15f
            val options = client.gameSettings
            // Slow down by tapping forward when arriving, to avoid overshooting.
            press(options.keyBindForward.keyCode, !last || distance > 0.7 || ticks % 3 == 0)
            press(options.keyBindJump.keyCode, next.y > player.posY + 0.5 && distance < 1.4)
            return null
        }

        override fun cleanup() = release()

        private fun press(code: Int, down: Boolean) = net.minecraft.client.settings.KeyBinding.setKeyBindState(code, down)

        private fun release() {
            press(client.gameSettings.keyBindForward.keyCode, false)
            press(client.gameSettings.keyBindJump.keyCode, false)
        }

        private fun result(player: EntityPlayerSP, problem: String?) = JsonObject().apply {
            addProperty("arrived", problem == null)
            problem?.let { addProperty("reason", it) }
            add("position", JsonObject().apply {
                addProperty("x", player.posX.rounded())
                addProperty("y", player.posY.rounded())
                addProperty("z", player.posZ.rounded())
            })
            addProperty("health", player.health)
            addProperty("seconds", ticks / 20.0)
        }
    }

    private fun terrainOf(world: WorldClient) = Terrain { x, y, z ->
        if (!isLoaded(world, x shr 4, z shr 4) || y < 0 || y > 255) return@Terrain Material.BLOCKED
        val pos = BlockPos(x, y, z)
        val state = world.getBlockState(pos)
        val block = state.block
        val material = state.material
        when {
            material.isLiquid || material === BlockMaterial.FIRE || block === Blocks.CACTUS -> Material.BLOCKED
            block is BlockFence || block is BlockWall || block is BlockFenceGate -> Material.BLOCKED
            else -> {
                val box = state.getCollisionBoundingBox(world, pos)
                // Carpets and thin snow are walked over.
                if (box == null || box.maxY <= 0.2) Material.OPEN else Material.SOLID
            }
        }
    }
}
