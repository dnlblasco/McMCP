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
import kotlin.math.roundToInt

/** How the panorama moves and reads the player's camera. */
interface Camera {
    /** Current yaw and pitch, in degrees. */
    fun rotation(): Pair<Double, Double>
    fun turn(yaw: Double, pitch: Double)
    fun capture(): Frame
}

class PanoramaTool(
    private val camera: Camera,
    private val sleep: (Long) -> Unit = Thread::sleep,
) : Tool {
    override val name = "panorama"
    override val controlsGame = true
    override val description =
        "Look all the way around the player in a single call: turns the camera in even steps and returns one image " +
            "with the views in a grid, each labelled with its yaw and compass direction. Much faster than scanning with " +
            "look to find trees, water, animals, mobs or buildings. To go towards something, call look with the yaw of " +
            "the view it appears in. The original camera angle is restored afterwards. Requires a loaded world with no menu open."
    override val inputSchema = schema {
        property("views", "integer", "Number of views around the player (default 6).", VIEWS)
        property("pitch", "integer", "Vertical angle of all views in degrees (default 10, slightly downwards).", PITCH)
    }

    override fun call(arguments: JsonObject): ToolResult {
        val views = arguments.int("views", 6, VIEWS)
        val pitch = arguments.int("pitch", 10, PITCH).toDouble()
        val (startYaw, startPitch) = camera.rotation()
        val shots = try {
            (0 until views).map { index ->
                val yaw = index * 360.0 / views
                camera.turn(yaw, pitch)
                // Give the renderer time to draw frames at the new angle.
                sleep(SETTLE_MS)
                yaw.roundToInt() to camera.capture()
            }
        } finally {
            runCatching { camera.turn(startYaw, startPitch) }
        }

        val image = compose(shots)
        val bytes = ByteArrayOutputStream().also { check(ImageIO.write(image, "jpeg", it)) }.toByteArray()
        val order = shots.joinToString { (yaw, _) -> "$yaw (${compass(yaw)})" }
        return ToolResult("$views views, left to right and top to bottom, yaw: $order", images = listOf(Image("image/jpeg", bytes)))
    }

    private companion object {
        val VIEWS = 4..12
        val PITCH = -90..90
        const val SETTLE_MS = 350L
    }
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
