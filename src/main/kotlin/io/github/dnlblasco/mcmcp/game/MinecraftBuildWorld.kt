package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.mojang.brigadier.exceptions.CommandSyntaxException
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.builder.Applied
import io.github.dnlblasco.mcmcp.builder.BlockSource
import io.github.dnlblasco.mcmcp.builder.BlockSpec
import io.github.dnlblasco.mcmcp.builder.BuildWorld
import io.github.dnlblasco.mcmcp.builder.Pos
import io.github.dnlblasco.mcmcp.builder.cuboids
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
//#if MC >= 11903
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
//#else
//$$ import io.github.dnlblasco.mcmcp.compat.ChatHooks
//#endif
import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import net.minecraft.commands.arguments.blocks.BlockStateParser
//#if MC < 11903
//$$ import net.minecraft.core.Registry
//#endif
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.IronBarsBlock
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.LevelResource

/**
 * Reads and places blocks for builds. In singleplayer they are set directly in the integrated server. On a
 * multiplayer server they are placed with `/fill` and `/setblock`, so the server decides what is allowed.
 *
 * Methods block until the work is done and must not be called from the client thread.
 */
class MinecraftBuildWorld(private val client: Minecraft, private val bridge: ClientBridge) : BuildWorld {
    private class Where(
        val dimension: ResourceKey<Level>,
        val server: IntegratedServer?,
        val address: String?,
        val minY: Int,
        val maxY: Int,
    )

    private val specs = ConcurrentHashMap<BlockState, BlockSpec>()

    /** Places blocks with commands even in singleplayer, so that tests can cover what happens on a server. */
    @Volatile
    var forceCommands = false

    @Volatile
    private var hideCommandFeedbackUntil = 0L

    init {
        //#if MC >= 11903
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, _ ->
        //#else
        //$$ ChatHooks.filter { message ->
        //#endif
            val key = (message.contents as? TranslatableContents)?.key
            key == null || System.nanoTime() - hideCommandFeedbackUntil > 0 ||
                !(key.startsWith("commands.fill.") || key.startsWith("commands.setblock."))
        }
    }

    private fun where(): Where = bridge.call {
        val level = client.level?.takeIf { client.player != null }
            ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")
        Where(level.dimension(), client.singleplayerServer?.takeUnless { forceCommands }, client.currentServer?.ip, Compat.minY(level), Compat.maxY(level))
    }

    override fun key(): String {
        val where = where()
        val place = where.server?.getWorldPath(LevelResource.ROOT)?.toAbsolutePath()?.normalize()?.toString()
            ?: where.address ?: "unknown"
        return "$place|${where.dimension.identifier()}"
    }

    override fun requireEditable() = bridge.call {
        val player = client.player?.takeIf { client.level != null }
            ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")
        val mode = client.gameMode?.playerMode
        if (mode != GameType.CREATIVE) {
            throw ToolException(
                "Building needs creative mode, and the player is in ${mode?.name?.lowercase() ?: "an unknown"} mode. " +
                    "Ask the user to switch to creative. Do not change the game mode unless they tell you to.",
            )
        }
        if (!Compat.canUseCommands(player)) {
            throw ToolException(
                if (client.singleplayerServer != null) {
                    "Building needs commands to be allowed in this world. The user can turn on Allow Commands when creating the world or in Open to LAN."
                } else {
                    "Building needs operator permissions on this server (to use /fill and /setblock), and the player does not have them. Do not look for a way around this."
                },
            )
        }
    }

    override fun source(): BlockSource {
        val where = where()
        // Blocks are copied a chunk section at a time, so that the game thread is asked once per 4096 blocks.
        val sections = HashMap<Pos, Array<BlockState>>()
        return BlockSource { pos ->
            if (pos.y !in where.minY..where.maxY) return@BlockSource BlockSpec.AIR
            val section = sections.getOrPut(Pos(pos.x shr 4, pos.y shr 4, pos.z shr 4)) { readSection(where, pos) }
            spec(section[(pos.y and 15 shl 8) or (pos.z and 15 shl 4) or (pos.x and 15)])
        }
    }

    private fun readSection(where: Where, pos: Pos): Array<BlockState> = onLevel(where) { level ->
        requireLoaded(where, level, pos)
        val cursor = BlockPos.MutableBlockPos()
        val (x, y, z) = Triple(pos.x shr 4 shl 4, pos.y shr 4 shl 4, pos.z shr 4 shl 4)
        Array(4096) { level.getBlockState(cursor.set(x + (it and 15), y + (it shr 8), z + (it shr 4 and 15))) }
    }

    private fun requireLoaded(where: Where, level: Level, pos: Pos) {
        if (where.server == null && !level.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4)) {
            throw ToolException("The area around $pos is not loaded on this client. Move the player closer to it, or build nearer to the player.")
        }
    }

    /** Runs [block] on the thread that owns the level that builds read and write. */
    private fun <T> onLevel(where: Where, block: (Level) -> T): T {
        val server = where.server ?: return bridge.call {
            block(client.level?.takeIf { it.dimension() == where.dimension } ?: throw ToolException("The player left the world."))
        }
        return try {
            CompletableFuture.supplyAsync({ block(server.getLevel(where.dimension) ?: throw ToolException("That dimension does not exist.")) }, server)
                .get(60, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun spec(state: BlockState): BlockSpec = specs.getOrPut(state) { BlockSpec.parse(BlockStateParser.serialize(state)) }

    override fun apply(changes: Map<Pos, BlockSpec>, replaceBlockEntities: Boolean): Applied {
        val where = where()
        changes.keys.firstOrNull { it.y !in where.minY..where.maxY }?.let {
            throw ToolException("$it is outside the world, which goes from y=${where.minY} to y=${where.maxY}. Nothing was built.")
        }
        val states = resolve(changes.values.toSet())
        val ordered = changes.entries.sortedBy { it.key.y }
        val server = where.server
        return if (server != null) applyDirectly(where, ordered, states, replaceBlockEntities) else applyWithCommands(where, changes, states, replaceBlockEntities)
    }

    /** Checks every kind of block before anything is placed, so that a typo does not leave half a build behind. */
    private fun resolve(kinds: Set<BlockSpec>): Map<BlockSpec, BlockState> {
        //#if MC >= 11903
        val blocks = bridge.call { client.connection!!.registryAccess().lookupOrThrow(Registries.BLOCK) }
        //#else
        //$$ val blocks = Registry.BLOCK
        //#endif
        val errors = ArrayList<String>()
        val result = kinds.associateWith { kind ->
            try {
                var state = BlockStateParser.parseForBlock(blocks, kind.toString(), false).blockState()
                // Leaves placed without a trunk would decay a minute after being built.
                if (state.block is LeavesBlock && "persistent" !in kind.properties) state = state.setValue(LeavesBlock.PERSISTENT, true)
                state
            } catch (e: CommandSyntaxException) {
                errors += "$kind: ${e.message}"
                null
            }
        }
        if (errors.isNotEmpty()) throw ToolException("Nothing was built, some blocks do not exist as written:\n${errors.take(10).joinToString("\n")}")
        @Suppress("UNCHECKED_CAST")
        return result as Map<BlockSpec, BlockState>
    }

    /** Why no more blocks should be placed. Returned and not thrown, so that what was placed so far can still be undone. */
    private fun stopReason(): String? {
        if (!ControlState.enabled) return "Stopped: the player pressed the panic key."
        return try {
            requireEditable()
            null
        } catch (e: ToolException) {
            "Stopped: ${e.message}"
        }
    }

    private fun applyDirectly(
        where: Where,
        changes: List<Map.Entry<Pos, BlockSpec>>,
        states: Map<BlockSpec, BlockState>,
        replaceBlockEntities: Boolean,
    ): Applied {
        val before = LinkedHashMap<Pos, BlockSpec>()
        val placed = ArrayList<Pair<Pos, BlockSpec>>()
        var skipped = 0
        var interrupted: String? = null
        for (batch in changes.chunked(BATCH)) {
            interrupted = stopReason()
            if (interrupted != null) break
            onLevel(where) { level ->
                for ((pos, kind) in batch) {
                    val at = BlockPos(pos.x, pos.y, pos.z)
                    val old = level.getBlockState(at)
                    val new = states.getValue(kind)
                    if (old == new) continue
                    if (!replaceBlockEntities && old.hasBlockEntity()) {
                        skipped++
                        continue
                    }
                    before[pos] = spec(old)
                    placed += pos to kind
                    level.setBlock(at, new, FLAGS, 512)
                }
            }
            // Leaves the server time for its own ticks between batches.
            Thread.sleep(20)
        }

        // Fences, panes, walls and stairs take their shape from their neighbours, which are only all there now.
        val after = LinkedHashMap<Pos, BlockSpec>()
        for (batch in placed.chunked(BATCH)) {
            onLevel(where) { level ->
                for ((pos, kind) in batch) {
                    val at = BlockPos(pos.x, pos.y, pos.z)
                    var state = level.getBlockState(at)
                    if (connects(state.block, kind)) {
                        val shaped = Block.updateFromNeighbourShapes(state, level, at)
                        if (shaped != state && shaped.block == state.block) {
                            level.setBlock(at, shaped, FLAGS, 512)
                            state = shaped
                        }
                    }
                    after[pos] = spec(state)
                }
            }
        }
        return Applied(before, after, skipped, interrupted = interrupted)
    }

    /** Whether [block] should work out its own shape, which it should unless the shape was spelled out. */
    private fun connects(block: Block, requested: BlockSpec) = when (block) {
        is StairBlock -> "shape" !in requested.properties
        is FenceBlock, is IronBarsBlock, is WallBlock -> requested.properties.keys.none { it in SIDES }
        else -> false
    }

    private fun applyWithCommands(
        where: Where,
        changes: Map<Pos, BlockSpec>,
        states: Map<BlockSpec, BlockState>,
        replaceBlockEntities: Boolean,
    ): Applied {
        val current = source()
        val before = LinkedHashMap<Pos, BlockSpec>()
        val wanted = LinkedHashMap<Pos, BlockState>()
        var skipped = 0
        val holdsData = HashMap<BlockSpec, Boolean>()
        for ((pos, kind) in changes) {
            val old = current.get(pos)
            val new = states.getValue(kind)
            if (old == spec(new)) continue
            if (!replaceBlockEntities && holdsData.getOrPut(old) { resolve(setOf(old)).getValue(old).hasBlockEntity() }) {
                skipped++
                continue
            }
            before[pos] = old
            wanted[pos] = new
        }

        // Clearing first and solid blocks next, so that torches, doors and the like have something to hold on to.
        val groups = cuboids(wanted).sortedWith(
            compareBy({ if (it.second.isAir) 0 else if (it.second.canOcclude()) 1 else 2 }, { it.first.min.y }),
        )
        var interrupted: String? = null
        for (batch in groups.chunked(COMMANDS_PER_TICK)) {
            interrupted = stopReason()
            if (interrupted != null) break
            hideCommandFeedbackUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            bridge.call {
                val connection = client.connection ?: throw ToolException("The connection to the server was lost.")
                for ((box, state) in batch) {
                    val block = BlockStateParser.serialize(state)
                    val (a, b) = box.min to box.max
                    runCommand(client,
                        if (a == b) "setblock ${a.x} ${a.y} ${a.z} $block" else "fill ${a.x} ${a.y} ${a.z} ${b.x} ${b.y} ${b.z} $block",
                    )
                }
            }
            Thread.sleep(50)
        }

        // Commands do not answer to us, so what happened is read back from the world.
        Thread.sleep(750)
        hideCommandFeedbackUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        val result = source()
        val changed = LinkedHashMap<Pos, BlockSpec>()
        val after = LinkedHashMap<Pos, BlockSpec>()
        var failed = 0
        for ((pos, state) in wanted) {
            val now = result.get(pos)
            if (now.id != spec(state).id && interrupted == null) failed++
            val old = before.getValue(pos)
            if (now != old) {
                changed[pos] = old
                after[pos] = now
            }
        }
        return Applied(changed, after, skipped, failed, interrupted)
    }

    private companion object {
        const val BATCH = 16_384
        const val COMMANDS_PER_TICK = 12
        const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS
        val SIDES = setOf("north", "east", "south", "west", "up")
    }
}
