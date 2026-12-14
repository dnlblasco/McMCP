package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException
import kotlin.math.floor
import kotlin.math.sqrt
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
//#if MC >= 11802
import net.minecraft.tags.TagKey
//#endif
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

private const val MAX_VISIBILITY_CHECKS = 1500

/** Finds the loaded blocks nearest to the player that match [query]. Must be called on the client thread. */
fun findBlocks(client: Minecraft, query: String, radius: Int, limit: Int, visibleOnly: Boolean): JsonObject {
    val player = client.player?.takeIf { client.level != null }
        ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")
    val level = client.level!!
    val matches = matcher(query)
    val eye = player.eyePosition
    val center = player.blockPosition()

    class Found(val pos: BlockPos, val state: BlockState, val distance: Double)

    val found = mutableListOf<Found>()
    for (cx in (center.x - radius shr 4)..(center.x + radius shr 4)) {
        for (cz in (center.z - radius shr 4)..(center.z + radius shr 4)) {
            if (!level.hasChunk(cx, cz)) continue
            val chunk = level.getChunk(cx, cz)
            chunk.sections.forEachIndexed { index, section ->
                val bottom = level.getSectionYFromSectionIndex(index) shl 4
                if (bottom > center.y + radius || bottom + 15 < center.y - radius) return@forEachIndexed
                // The palette says whether the section can contain a match at all, which skips most of them.
                //#if MC >= 11800
                if (section.hasOnlyAir() || !section.maybeHas { matches(it) }) return@forEachIndexed
                //#else
                //$$ if (section == null || section.isEmpty || !section.maybeHas { matches(it) }) return@forEachIndexed
                //#endif
                for (x in 0..15) for (y in 0..15) for (z in 0..15) {
                    val state = section.getBlockState(x, y, z)
                    if (state.isAir || !matches(state)) continue
                    val pos = BlockPos((cx shl 4) + x, bottom + y, (cz shl 4) + z)
                    //#if MC >= 11802
                    val distance = sqrt(pos.distToCenterSqr(eye.x, eye.y, eye.z))
                    //#else
                    //$$ val distance = sqrt(pos.distSqr(eye.x, eye.y, eye.z, true))
                    //#endif
                    if (distance <= radius) found += Found(pos, state, distance)
                }
            }
        }
    }
    found.sortBy { it.distance }

    val selected = if (visibleOnly) {
        found.asSequence().take(MAX_VISIBILITY_CHECKS).filter { isVisible(level, player, eye, it.pos) }.take(limit).toList()
    } else {
        found.take(limit)
    }
    return JsonObject().apply {
        add("blocks", JsonArray().apply {
            selected.forEach {
                add(JsonObject().apply {
                    addProperty("id", BuiltInRegistries.BLOCK.getKey(it.state.block).toString())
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

private fun matcher(query: String): (BlockState) -> Boolean {
    val isTag = query.startsWith("#")
    val name = query.removePrefix("#")
    val id = Identifier.tryParse(name) ?: throw ToolException("'$query' is not a valid block id or tag.")
    if (isTag) {
        //#if MC >= 11802
        val tag = TagKey.create(Registries.BLOCK, id)
        //#else
        //$$ val tag = net.minecraft.tags.BlockTags.getAllTags().getTag(id) ?: throw ToolException("There is no block tag '#$id'.")
        //#endif
        return { it.`is`(tag) }
    }
    val block = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow {
        ToolException("There is no block '$id'. Use an id like minecraft:oak_log, or a tag like #minecraft:logs.")
    }
    return { it.`is`(block) }
}

/** Uses visual shapes, so that grass and glass do not hide what is behind them. Whether there is a clear line from the player's eyes to the center of the block or of one of its faces. */
private fun isVisible(level: ClientLevel, player: net.minecraft.world.entity.Entity, eye: Vec3, pos: BlockPos): Boolean {
    val center = Vec3.atCenterOf(pos)
    val points = listOf(center) + Direction.entries.map { center.add(Vec3.atLowerCornerOf(Compat.normal(it)).scale(0.45)) }
    return points.any { point ->
        val hit = level.clip(ClipContext(eye, point, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
        hit.type == HitResult.Type.MISS || hit.blockPos == pos
    }
}
