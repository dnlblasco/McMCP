package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.Image
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import java.awt.Color
import java.awt.Font
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The surface around the player seen from above: one RGB color and height per column, row by row from north to
 * south. A null color means the column is not loaded.
 */
class Terrain2D(
    val minX: Int,
    val minZ: Int,
    val size: Int,
    val colors: Array<Int?>,
    val heights: IntArray,
    val playerX: Double,
    val playerY: Double,
    val playerZ: Double,
    val yaw: Double,
)

class MapTool(private val read: (radius: Int) -> Terrain2D) : Tool {
    override val name = "map"
    override val description =
        "Get a top-down map of the terrain around the player, as an image. North is up and east is right, colors are " +
            "those of Minecraft maps (trees dark green, water blue), higher ground is lighter, grid lines are labelled " +
            "with world coordinates and the red arrow is the player and where they face. Use it to find water, woods " +
            "or flat ground before walking somewhere with goto. Requires a loaded world."
    override val inputSchema = schema {
        property("radius", "integer", "Blocks shown in each direction from the player (default 48).", RADIUS)
    }

    override fun call(arguments: JsonObject): ToolResult {
        val terrain = read(arguments.int("radius", 48, RADIUS))
        val bytes = ByteArrayOutputStream().also { check(ImageIO.write(render(terrain), "png", it)) }.toByteArray()
        val loaded = terrain.heights.filterIndexed { index, _ -> terrain.colors[index] != null }
        val text = "x ${terrain.minX}..${terrain.minX + terrain.size - 1}, z ${terrain.minZ}..${terrain.minZ + terrain.size - 1}. " +
            "Player at ${terrain.playerX.roundToInt()}, ${terrain.playerY.roundToInt()}, ${terrain.playerZ.roundToInt()}." +
            if (loaded.isEmpty()) "" else " Surface height ${loaded.min()}..${loaded.max()}."
        return ToolResult(text, images = listOf(Image("image/png", bytes)))
    }

    private companion object {
        val RADIUS = 8..128
    }
}

internal fun render(terrain: Terrain2D): BufferedImage {
    val scale = (640 / terrain.size).coerceAtLeast(2)
    val side = terrain.size * scale
    val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()

    for (row in 0 until terrain.size) for (column in 0 until terrain.size) {
        val index = row * terrain.size + column
        val color = terrain.colors[index] ?: continue
        val relief = ((terrain.heights[index] - terrain.playerY) * 0.025).coerceIn(-0.45, 0.45)
        fun channel(shift: Int): Int {
            val value = color shr shift and 0xFF
            return (if (relief > 0) value + (255 - value) * relief else value * (1 + relief)).roundToInt()
        }
        graphics.color = Color(channel(16), channel(8), channel(0))
        graphics.fillRect(column * scale, row * scale, scale, scale)
    }

    val step = if (terrain.size > 160) 64 else if (terrain.size > 48) 32 else 8
    graphics.font = Font(Font.SANS_SERIF, Font.BOLD, 12)
    for (offset in 0 until terrain.size) {
        val x = terrain.minX + offset
        val z = terrain.minZ + offset
        val position = offset * scale
        if (Math.floorMod(x, step) == 0) {
            graphics.color = Color(255, 255, 255, 60)
            graphics.drawLine(position, 0, position, side)
            graphics.color = Color.WHITE
            graphics.drawString("x$x", position + 2, 12)
        }
        if (Math.floorMod(z, step) == 0) {
            graphics.color = Color(255, 255, 255, 60)
            graphics.drawLine(0, position, side, position)
            graphics.color = Color.WHITE
            graphics.drawString("z$z", 2, position - 2)
        }
    }

    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val px = (terrain.playerX - terrain.minX) * scale
    val pz = (terrain.playerZ - terrain.minZ) * scale
    // Yaw 0 faces south (down on the map) and grows clockwise.
    val angle = Math.toRadians(terrain.yaw)
    fun point(forward: Double, right: Double) =
        (px - sin(angle) * forward - cos(angle) * right).roundToInt() to (pz + cos(angle) * forward - sin(angle) * right).roundToInt()
    val arrow = Polygon()
    for ((x, y) in listOf(point(14.0, 0.0), point(-8.0, 9.0), point(-3.0, 0.0), point(-8.0, -9.0))) arrow.addPoint(x, y)
    graphics.color = Color.RED
    graphics.fillPolygon(arrow)
    graphics.color = Color.WHITE
    graphics.drawPolygon(arrow)
    graphics.dispose()
    return image
}
