package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.Image
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Renders what the player would see from where they stand, without moving their camera. */
fun interface Camera {
    /** [height] raises the camera that many blocks above the player's eyes, as far as there is room. */
    fun capture(yaw: Double, pitch: Double, height: Int): Frame
}

class PanoramaTool(private val camera: Camera) : Tool {
    override val name = "panorama"
    override val description =
        "See all the way around the player in a single call: returns one image with several views in a grid, each " +
            "labelled with its yaw and compass direction. The views are rendered off screen, so the player's camera " +
            "does not move, and dark scenes are brightened. Much faster than scanning with look to find trees, water, " +
            "animals, mobs or buildings. To face something, call look with the yaw of the view it appears in. " +
            "Requires a loaded world."
    override val inputSchema = schema {
        property("views", "integer", "Number of views around the player (default 6).", VIEWS)
        property("pitch", "integer", "Vertical angle of all views in degrees (default 10, slightly downwards).", PITCH)
        property("height", "integer", "Raise the camera this many blocks above the player's eyes, to see over grass or walls (default 0).", HEIGHT)
    }

    override fun call(arguments: JsonObject): ToolResult {
        val views = arguments.int("views", 6, VIEWS)
        val pitch = arguments.int("pitch", 10, PITCH).toDouble()
        val height = arguments.int("height", 0, HEIGHT)
        val shots = (0 until views).map { index ->
            val yaw = index * 360.0 / views
            yaw.roundToInt() to brighten(camera.capture(yaw, pitch, height))
        }

        val image = compose(shots)
        val bytes = ByteArrayOutputStream().also { check(ImageIO.write(image, "jpeg", it)) }.toByteArray()
        val order = shots.joinToString { (yaw, _) -> "$yaw (${compass(yaw)})" }
        return ToolResult("$views views, left to right and top to bottom, yaw: $order", images = listOf(Image("image/jpeg", bytes)))
    }

    private companion object {
        val VIEWS = 4..12
        val PITCH = -90..90
        val HEIGHT = 0..32
    }
}

private const val TARGET_LUMINANCE = 0.35

/** Applies a gamma curve to frames that are too dark to make anything out, such as at night. */
internal fun brighten(frame: Frame): Frame {
    fun channel(pixel: Int, shift: Int) = pixel shr shift and 0xFF
    var total = 0.0
    var samples = 0
    for (index in frame.pixels.indices step 7) {
        val pixel = frame.pixels[index]
        total += (0.299 * channel(pixel, 16) + 0.587 * channel(pixel, 8) + 0.114 * channel(pixel, 0)) / 255
        samples++
    }
    val mean = if (samples == 0) 1.0 else total / samples
    if (mean >= TARGET_LUMINANCE || mean <= 0.0) return frame

    val gamma = (ln(TARGET_LUMINANCE) / ln(mean)).coerceAtLeast(0.35)
    val curve = IntArray(256) { ((it / 255.0).pow(gamma) * 255).roundToInt() }
    val pixels = IntArray(frame.pixels.size) {
        val pixel = frame.pixels[it]
        (0xFF shl 24) or (curve[channel(pixel, 16)] shl 16) or (curve[channel(pixel, 8)] shl 8) or curve[channel(pixel, 0)]
    }
    return Frame(frame.width, frame.height, pixels)
}

/** Name of the direction the player faces at [yaw], where 0 is south and 90 is west. */
internal fun compass(yaw: Int): String {
    val names = listOf("S", "SW", "W", "NW", "N", "NE", "E", "SE")
    return names[(Math.floorMod(yaw, 360) / 45.0).roundToInt() % 8]
}

private const val TILE_WIDTH = 427

internal fun compose(shots: List<Pair<Int, Frame>>): BufferedImage {
    val columns = if (shots.size <= 4) 2 else 3
    val tiles = shots.map { (yaw, frame) -> yaw to scale(frame, TILE_WIDTH) }
    val width = tiles.maxOf { it.second.width }
    val height = tiles.maxOf { it.second.height }
    val rows = ceil(shots.size / columns.toDouble()).toInt()
    val image = BufferedImage(width * columns, height * rows, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()
    graphics.font = Font(Font.SANS_SERIF, Font.BOLD, 16)
    tiles.forEachIndexed { index, (yaw, tile) ->
        val x = index % columns * width
        val y = index / columns * height
        graphics.drawImage(tile, x, y, null)
        val label = "yaw $yaw (${compass(yaw)})"
        graphics.color = Color.BLACK
        graphics.fillRect(x, y, graphics.fontMetrics.stringWidth(label) + 12, 22)
        graphics.color = Color.WHITE
        graphics.drawString(label, x + 6, y + 17)
    }
    graphics.dispose()
    return image
}
