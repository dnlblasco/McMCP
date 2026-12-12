package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.builder.Applied
import io.github.dnlblasco.mcmcp.builder.BlockSource
import io.github.dnlblasco.mcmcp.builder.BlockSpec
import io.github.dnlblasco.mcmcp.builder.BuildWorld
import io.github.dnlblasco.mcmcp.builder.Pos
import io.github.dnlblasco.mcmcp.builder.cuboids
import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.protocol.ToolException
import net.minecraft.block.Block
import net.minecraft.block.BlockLeaves
import net.minecraft.block.properties.IProperty
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.init.Blocks
import net.minecraft.server.integrated.IntegratedServer
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.world.World
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * Reads and places blocks for builds, with the block ids and states of the versions before 1.13. In singleplayer they
 * are set directly in the integrated server. On a multiplayer server they are placed with `/fill` and `/setblock`, so
 * the server decides what is allowed.
 *
 * Methods block until the work is done and must not be called from the client thread.
 */
class MinecraftBuildWorld(private val client: Minecraft, private val bridge: ClientBridge) : BuildWorld {
    private class Where(val dimension: Int, val server: IntegratedServer?, val address: String?)

    private val specs = ConcurrentHashMap<IBlockState, BlockSpec>()

    /** Places blocks with commands even in singleplayer, so that tests can cover what happens on a server. */
    @Volatile
    var forceCommands = false

    @Volatile
    private var hideCommandFeedbackUntil = 0L

    init {
        Platform.filterSystemMessages { message ->
            val key = (message as? TextComponentTranslation)?.key
            key == null || System.nanoTime() - hideCommandFeedbackUntil > 0 ||
                !(key.startsWith("commands.fill.") || key.startsWith("commands.setblock."))
        }
    }

    private fun where(): Where = bridge.call {
        val world = client.world?.takeIf { client.player != null }
            ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")
        Where(world.provider.dimension, client.integratedServer?.takeIf { client.isIntegratedServerRunning && !forceCommands }, client.currentServerData?.serverIP)
    }

    override fun key(): String {
        val where = where()
//#if MC >= 11200
        val place = where.server?.let { File(client.gameDir, "saves/${it.folderName}").absolutePath } ?: where.address ?: "unknown"
//#else
//$$         val place = where.server?.let { File(client.mcDataDir, "saves/${it.folderName}").absolutePath } ?: where.address ?: "unknown"
//#endif
        return "$place|${where.dimension}"
    }

    override fun requireEditable() = bridge.call {
        if (client.player == null || client.world == null) throw ToolException("No world is loaded. Use world_open or server_connect first.")
        val mode = Compat.gameMode(client)
        if (mode != GameMode.CREATIVE) {
            throw ToolException(
                "Building needs creative mode, and the player is in ${mode?.name?.lowercase() ?: "an unknown"} mode. " +
                    "Ask the user to switch to creative. Do not change the game mode unless they tell you to.",
            )
        }
        if (!Compat.canUseCommands(client)) {
            throw ToolException(
                if (client.integratedServer != null) {
                    "Building needs commands to be allowed in this world. The user can turn on Allow Cheats when creating the world or in Open to LAN."
                } else {
                    "Building needs operator permissions on this server (to use /fill and /setblock), and the player does not have them. Do not look for a way around this."
                },
            )
        }
    }

    override fun source(): BlockSource {
        val where = where()
        // Blocks are copied a chunk section at a time, so that the game thread is asked once per 4096 blocks.
        val sections = HashMap<Pos, Array<IBlockState>>()
        return BlockSource { pos ->
            if (pos.y !in MIN_Y..MAX_Y) return@BlockSource BlockSpec.AIR
            val section = sections.getOrPut(Pos(pos.x shr 4, pos.y shr 4, pos.z shr 4)) { readSection(where, pos) }
            spec(section[(pos.y and 15 shl 8) or (pos.z and 15 shl 4) or (pos.x and 15)])
        }
    }

    private fun readSection(where: Where, pos: Pos): Array<IBlockState> = onWorld(where) { world ->
        if (where.server == null && !world.isBlockLoaded(BlockPos(pos.x, pos.y, pos.z))) {
            throw ToolException("The area around $pos is not loaded on this client. Move the player closer to it, or build nearer to the player.")
        }
        val x = pos.x shr 4 shl 4
        val y = pos.y shr 4 shl 4
        val z = pos.z shr 4 shl 4
        Array(4096) { world.getBlockState(BlockPos(x + (it and 15), y + (it shr 8), z + (it shr 4 and 15))) }
    }

    /** Runs [block] on the thread that owns the world that builds read and write. */
    private fun <T> onWorld(where: Where, block: (World) -> T): T {
        val server = where.server ?: return bridge.call {
            block(client.world?.takeIf { it.provider.dimension == where.dimension } ?: throw ToolException("The player left the world."))
        }
        return try {
//#if MC >= 11100
            @Suppress("UNCHECKED_CAST")
            server.callFromMainThread(Callable { block(server.getWorld(where.dimension)) }).get(60, TimeUnit.SECONDS) as T
//#else
//$$             @Suppress("UNCHECKED_CAST")
            server.callFromMainThread(Callable { block(server.worldServerForDimension(where.dimension)) }).get(60, TimeUnit.SECONDS) as T
//#endif
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun spec(state: IBlockState): BlockSpec = specs.getOrPut(state) {
        val properties = LinkedHashMap<String, String>()
//#if MC >= 10808
        for ((property, value) in state.properties) properties[property.name] = nameOf(property, value)
//#else
//$$         @Suppress("UNCHECKED_CAST")
//$$         for ((property, value) in state.properties as Map<IProperty, Comparable<*>>) properties[property.name] = nameOf(property, value)
//#endif
        BlockSpec(Block.REGISTRY.getNameForObject(state.block).toString(), properties)
    }

//#if MC >= 10808
    @Suppress("UNCHECKED_CAST")
    private fun nameOf(property: IProperty<*>, value: Comparable<*>): String = (property as IProperty<Comparable<Any>>).getName(value as Comparable<Any>)

    @Suppress("UNCHECKED_CAST")
    private fun with(state: IBlockState, property: IProperty<*>, value: Any): IBlockState =
        state.withProperty(property as IProperty<Comparable<Any>>, value as Comparable<Any>)

    @Suppress("UNCHECKED_CAST")
    private fun valuesOf(property: IProperty<*>) = property.allowedValues as Collection<Comparable<*>>
//#else
//$$     private fun nameOf(property: IProperty, value: Comparable<*>): String = property.getName(value)
//$$ 
//$$     private fun with(state: IBlockState, property: IProperty, value: Any): IBlockState = state.withProperty(property, value as Comparable<*>)
//$$ 
//$$     @Suppress("UNCHECKED_CAST")
//$$     private fun valuesOf(property: IProperty) = property.allowedValues as Collection<Comparable<*>>
//#endif

    private fun resolveOne(kind: BlockSpec): IBlockState {
        val id = ResourceLocation(kind.id)
        if (!Block.REGISTRY.containsKey(id)) {
            throw ToolException("$kind: there is no such block. This version of Minecraft uses the ids from before 1.13, such as stonebrick, planks[variant=spruce] or wool[color=red].")
        }
        val block = Block.REGISTRY.getObject(id) as Block
        var state = block.defaultState
        for ((name, text) in kind.properties) {
            val property = state.propertyKeys.find { it.name == name }
                ?: throw ToolException("$kind: ${kind.id} has no property '$name'. It has: ${state.propertyKeys.joinToString { it.name }.ifEmpty { "none" }}")
            val value = valuesOf(property).find { nameOf(property, it) == text }
                ?: throw ToolException("$kind: '$name' cannot be '$text'. It can be: ${valuesOf(property).joinToString { nameOf(property, it) }}")
            state = with(state, property, value)
        }
        // Leaves placed without a trunk would decay a minute after being built.
        if (block is BlockLeaves && "decayable" !in kind.properties) state = state.withProperty(BlockLeaves.DECAYABLE, false)
        return state
    }

    /** Checks every kind of block before anything is placed, so that a typo does not leave half a build behind. */
    private fun resolve(kinds: Set<BlockSpec>): Map<BlockSpec, IBlockState> {
        val errors = ArrayList<String>()
        val result = HashMap<BlockSpec, IBlockState>()
        for (kind in kinds) {
            try {
                result[kind] = resolveOne(kind)
            } catch (e: ToolException) {
                errors += e.message.orEmpty()
            }
        }
        if (errors.isNotEmpty()) throw ToolException("Nothing was built, some blocks do not exist as written:\n${errors.take(10).joinToString("\n")}")
        return result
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

    override fun apply(changes: Map<Pos, BlockSpec>, replaceBlockEntities: Boolean): Applied {
        val where = where()
        changes.keys.firstOrNull { it.y !in MIN_Y..MAX_Y }?.let {
            throw ToolException("$it is outside the world, which goes from y=$MIN_Y to y=$MAX_Y. Nothing was built.")
        }
        val states = resolve(changes.values.toSet())
        return if (where.server != null) applyDirectly(where, changes.entries.sortedBy { it.key.y }, states, replaceBlockEntities) else applyWithCommands(changes, states, replaceBlockEntities)
    }

    private fun applyDirectly(
        where: Where,
        changes: List<Map.Entry<Pos, BlockSpec>>,
        states: Map<BlockSpec, IBlockState>,
        replaceBlockEntities: Boolean,
    ): Applied {
        val before = LinkedHashMap<Pos, BlockSpec>()
        val after = LinkedHashMap<Pos, BlockSpec>()
        var skipped = 0
        var interrupted: String? = null
        for (batch in changes.chunked(BATCH)) {
            interrupted = stopReason()
            if (interrupted != null) break
            onWorld(where) { world ->
                for ((pos, kind) in batch) {
                    val at = BlockPos(pos.x, pos.y, pos.z)
                    val old = world.getBlockState(at)
                    val new = states.getValue(kind)
                    if (old == new) continue
                    if (old.block.hasTileEntity(old)) {
                        if (!replaceBlockEntities) {
                            skipped++
                            continue
                        }
                        // Otherwise chests would spill their contents when replaced.
                        world.removeTileEntity(at)
                    }
                    before[pos] = spec(old)
                    world.setBlockState(at, new, FLAGS)
                    after[pos] = spec(world.getBlockState(at))
                }
            }
            // Leaves the server time for its own ticks between batches.
            Thread.sleep(20)
        }
        return Applied(before, after, skipped, interrupted = interrupted)
    }

    private fun applyWithCommands(
        changes: Map<Pos, BlockSpec>,
        states: Map<BlockSpec, IBlockState>,
        replaceBlockEntities: Boolean,
    ): Applied {
        val current = source()
        val before = LinkedHashMap<Pos, BlockSpec>()
        val wanted = LinkedHashMap<Pos, IBlockState>()
        var skipped = 0
        for ((pos, kind) in changes) {
            val old = current.get(pos)
            val new = states.getValue(kind)
            if (old == spec(new)) continue
            val oldState = resolveOne(old)
            if (!replaceBlockEntities && oldState.block.hasTileEntity(oldState)) {
                skipped++
                continue
            }
            before[pos] = old
            wanted[pos] = new
        }
        // Clearing first and solid blocks next, so that torches, doors and the like have something to hold on to.
        val groups = cuboids(wanted).sortedWith(
            compareBy({ if (it.second.block === Blocks.AIR) 0 else if (it.second.isOpaqueCube) 1 else 2 }, { it.first.min.y }),
        )
        var interrupted: String? = null
        for (batch in groups.chunked(COMMANDS_PER_TICK)) {
            interrupted = stopReason()
            if (interrupted != null) break
            hideCommandFeedbackUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            bridge.call {
                for ((box, state) in batch) {
                    val block = "${Block.REGISTRY.getNameForObject(state.block)} ${state.block.getMetaFromState(state)}"
                    val a = box.min
                    val b = box.max
                    runCommand(
                        client,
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
        const val MIN_Y = 0
        const val MAX_Y = 255
        const val BATCH = 16_384
        const val COMMANDS_PER_TICK = 12
        const val FLAGS = 2 or 16
    }
}
