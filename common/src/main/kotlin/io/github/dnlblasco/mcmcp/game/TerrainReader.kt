package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.Terrain2D
import kotlin.math.floor
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.levelgen.Heightmap

/** Samples the surface around the player for the map. Must be called on the client thread. */
fun readTerrain(client: Minecraft, radius: Int): Terrain2D {
    val player = client.player?.takeIf { client.level != null }
        ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")
    val level = client.level!!
    val size = radius * 2 + 1
    val minX = floor(player.x).toInt() - radius
    val minZ = floor(player.z).toInt() - radius
    val colors = arrayOfNulls<Int>(size * size)
    val heights = IntArray(size * size)
    val pos = BlockPos.MutableBlockPos()
    for (row in 0 until size) for (column in 0 until size) {
        val x = minX + column
        val z = minZ + row
        if (!level.hasChunk(x shr 4, z shr 4)) continue
        var y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        var color = 0
        // Glass and similar blocks have no map color: show what is below them.
        while (y >= Compat.minY(level)) {
            pos.set(x, y, z)
            color = level.getBlockState(pos).getMapColor(level, pos).col
            if (color != 0) break
            y--
        }
        if (color == 0) continue
        colors[row * size + column] = color
        heights[row * size + column] = y
    }
    return Terrain2D(minX, minZ, size, colors, heights, player.x, player.y, player.z, player.yRot.toDouble())
}
