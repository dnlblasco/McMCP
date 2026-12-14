package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.builder.BlockSource
import io.github.dnlblasco.mcmcp.builder.Box
import io.github.dnlblasco.mcmcp.builder.BuildSession
import io.github.dnlblasco.mcmcp.builder.Inspection
import io.github.dnlblasco.mcmcp.builder.Schematics
import io.github.dnlblasco.mcmcp.protocol.Image
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

class Viewpoint(val x: Double, val y: Double, val z: Double, val yaw: Double, val pitch: Double)

fun interface ViewCamera {
    fun capture(viewpoint: Viewpoint): Frame
}

/** Directions to look at a build from, as the offset of the camera from its centre. */
private val PRESETS = linkedMapOf(
    "front" to Triple(0.0, 0.35, 1.0),
    "back" to Triple(0.0, 0.35, -1.0),
    "left" to Triple(-1.0, 0.35, 0.0),
    "right" to Triple(1.0, 0.35, 0.0),
    "top" to Triple(0.0, 1.0, 0.001),
    "iso_se" to Triple(1.0, 0.85, 1.0),
    "iso_sw" to Triple(-1.0, 0.85, 1.0),
    "iso_ne" to Triple(1.0, 0.85, -1.0),
    "iso_nw" to Triple(-1.0, 0.85, -1.0),
)

internal fun viewpoint(x: Double, y: Double, z: Double, targetX: Double, targetY: Double, targetZ: Double): Viewpoint {
    val (dx, dy, dz) = Triple(targetX - x, targetY - y, targetZ - z)
    return Viewpoint(x, y, z, Math.toDegrees(atan2(-dx, dz)), Math.toDegrees(-atan2(dy, hypot(dx, dz))))
}

internal fun presetViewpoint(box: Box, preset: String): Viewpoint {
    val (dx, dy, dz) = PRESETS[preset] ?: throw ToolException("'preset' must be one of ${PRESETS.keys.joinToString()}")
    val center = Triple((box.min.x + box.max.x + 1) / 2.0, (box.min.y + box.max.y + 1) / 2.0, (box.min.z + box.max.z + 1) / 2.0)
    val size = maxOf(box.max.x - box.min.x, box.max.y - box.min.y, box.max.z - box.min.z) + 1
    val distance = size * 1.05 + 6
    val length = sqrt(dx * dx + dy * dy + dz * dz)
    return viewpoint(
        center.first + dx / length * distance, center.second + dy / length * distance, center.third + dz / length * distance,
        center.first, center.second, center.third,
    )
}

private fun JsonObject.box(): Box = Box.of(
    position("from") ?: throw ToolException("'from' is required"),
    position("to") ?: throw ToolException("'to' is required"),
)

fun buildViewTools(session: BuildSession, source: () -> BlockSource, camera: ViewCamera, schematics: Schematics): List<Tool> = listOf(
    SessionlessTool(
        "build_view",
        "Look at a build from any angle and get the picture. The game's camera flies there on the player's screen. In creative with " +
            "permission to use commands the player is left there, flying, so they can watch what you build next; otherwise the camera comes back. Either give a preset with the build's corners (from, to), which frames the whole " +
            "build, or give position and target for a close-up of a detail or an interior. front looks at the south (+z) face.",
        schema {
            property("preset", "string", "Standard angle, framing the region from..to.", options = PRESETS.keys.toList())
            positionProperty("from", "One corner of the build, with preset.")
            positionProperty("to", "The opposite corner of the build, with preset.")
            positionProperty("position", "Where to put the camera, instead of a preset.")
            positionProperty("target", "The block to look at, with position.")
            property("max_width", "integer", "Downscale the image to at most this width in pixels (default 1024).", 64..4096)
        },
        controlsGame = true,
    ) { arguments ->
        val position = arguments.position("position")
        val view = if (position != null) {
            val target = arguments.position("target") ?: throw ToolException("'target' is required with 'position'")
            viewpoint(position.x + 0.5, position.y + 0.5, position.z + 0.5, target.x + 0.5, target.y + 0.5, target.z + 0.5)
        } else {
            presetViewpoint(arguments.box(), arguments.string("preset") ?: throw ToolException("Pass 'preset' with 'from' and 'to', or 'position' with 'target'"))
        }
        val image = scale(brighten(camera.capture(view)), arguments.int("max_width", 1024, 64..4096))
        val bytes = ByteArrayOutputStream().also { check(ImageIO.write(image, "jpeg", it)) }.toByteArray()
        ToolResult(
            "Camera at ${view.x.toInt()}, ${view.y.toInt()}, ${view.z.toInt()}, yaw ${view.yaw.toInt()}, pitch ${view.pitch.toInt()}",
            images = listOf(Image("image/jpeg", bytes)),
        )
    },
    SessionlessTool(
        "build_query",
        "Read the blocks in a region of the world: how many there are of each kind, their positions if there are few, and " +
            "optionally a height map. Use it to study the terrain before building on it.",
        schema(required = listOf("from", "to")) {
            positionProperty("from", "One corner of the region.")
            positionProperty("to", "The opposite corner.")
            property("heights", "boolean", "Also return the height of the highest block in every column (default false).")
        },
        controlsGame = false,
    ) { arguments -> ToolResult(Inspection.query(source(), arguments.box(), arguments.boolean("heights", false)).toString()) },
    SessionlessTool(
        "build_check",
        "Check a build for mistakes that are easy to miss in a screenshot: blocks floating in the air, doors missing a half, " +
            "doors blocked by walls. Give the corners of the build, including the layer it stands on.",
        schema(required = listOf("from", "to")) {
            positionProperty("from", "One corner of the build.")
            positionProperty("to", "The opposite corner.")
        },
        controlsGame = false,
    ) { arguments -> ToolResult(Inspection.check(source(), arguments.box()).toString()) },
    SessionlessTool(
        "build_schematic",
        "Save a region of the world as a Sponge .schem file, or build one that was saved or that the user put in " +
            "config/mcmcp/schematics. Blocks only: the contents of chests and signs are not included.",
        schema(required = listOf("action")) {
            property("action", "string", "What to do.", options = listOf("list", "export", "import"))
            property("name", "string", "Name of the schematic, without .schem. Lowercase letters, digits, '_' and '-'.")
            positionProperty("from", "One corner of the region to export.")
            positionProperty("to", "The opposite corner of the region to export.")
            positionProperty("at", "Where the lowest north-west corner of an imported schematic goes.")
            property("include_air", "boolean", "When importing, also clear the blocks where the schematic has air (default false).")
        },
        controlsGame = true,
    ) { arguments ->
        fun name() = arguments.string("name") ?: throw ToolException("'name' is required")
        val result = when (arguments.string("action")) {
            "list" -> JsonObject().apply {
                add("schematics", com.google.gson.JsonArray().also { array -> schematics.names().forEach(array::add) })
            }
            "export" -> JsonObject().apply {
                addProperty("saved", name())
                addProperty("blocks", schematics.export(name(), source(), arguments.box()))
            }
            "import" -> session.commit(
                schematics.read(name(), arguments.position("at") ?: throw ToolException("'at' is required to import"), arguments.boolean("include_air", false)),
                "import ${name()}",
                replaceBlockEntities = false,
            )
            else -> throw ToolException("'action' must be list, export or import")
        }
        ToolResult(result.toString(), isError = result.has("interrupted"))
    },
    SessionlessTool(
        "build_guide",
        "How to make a large Minecraft build that looks good: planning, palettes, the order to build in and how to review " +
            "it. Read this before building anything bigger than a few dozen blocks.",
        schema(),
        controlsGame = false,
    ) { ToolResult(BUILD_GUIDE) },
)

private class SessionlessTool(
    override val name: String,
    override val description: String,
    override val inputSchema: JsonObject,
    override val controlsGame: Boolean,
    private val run: (JsonObject) -> ToolResult,
) : Tool {
    override fun call(arguments: JsonObject) = run(arguments)
}

internal val BUILD_GUIDE = """
    # Building in Minecraft

    Aim for something the player will want to screenshot, at whatever size they asked for. A plain box with a roof is a failure.

    ## Before placing anything
    - Find out where you are (player_get) and what the ground is like (build_query with heights). Build in front of the player, not on top of them, and do not flatten or overwrite things that are already there unless that is the task. Protect what must survive with build_protect.
    - Make a checkpoint (build_history, action checkpoint) so the whole thing can be reverted.
    - Decide on:
      - Concept: one memorable idea with a story. What is this place and who lives here? If the user showed a reference, follow its composition, silhouette and palette.
      - Scale: follow any size they gave exactly. Otherwise size it for its purpose. A cabin is small and perfect, a castle has courtyards and towers you can walk through. Put the effort into detail, not filler volume.
      - Silhouette: interesting from far away and asymmetric. Varied heights, stepped masses, one clear focal point.
      - Palette: 6 to 10 blocks with roles (primary, secondary, accent, roof, trim, floor, variation). Every large surface mixes at least 3 similar blocks.

    ## Build in passes, from big to small
    1. Massing: terrain, foundations and main volumes. fill, ellipsoid, cylinder, hollow_box. Natural things are irregular: overlap several ellipsoids with different radii.
    2. Structure: walls with real thickness, corner pillars, floors, stairs, arches, towers, roofs with overhangs. Set windows back from the wall so they have depth. Trim lines in a contrasting block.
    3. Detail: break up flat planes with balconies, chimneys, beams, planters, railings. Furnish anything that can be entered.
    4. Texture and age: scatter to blend materials and add moss and cracks, place_above for flowers and ferns.
    5. Light and life: lanterns, campfires, paths that lead the eye, props that tell the story. Interiors need light or mobs will spawn.
    6. Context: paths, plants and trees around it, so it belongs where it is. Nothing floats unless it is meant to.

    ## How to work
    - Write one script_run per pass, using its `build` library with loops and maths. One pass is one undoable edit, so a pass you dislike is a single undo.
    - Name parts with components (west_tower, main_roof) so they can be moved or rebuilt.
    - Stairs need facing and half, slabs need type, logs need axis. Fences, panes and walls connect by themselves. Use the door operation for doors. Leaves are made persistent automatically.
    - Save generators that could be useful again (trees, towers, lamp posts) with script_save, and check script_list before writing a new one.

    ## Review it like an art director
    After each major pass, look at it: build_view with preset iso_se and iso_nw, then front and top, then position and target for details and interiors. Ask:
    - Is the silhouette interesting? Is there a focal point?
    - Any large single-material surface, flat wall, flat roof, one-block-thin wall, or identical repeated module?
    - Is there enough detail at eye level?
    - Does it match what was asked for?
    Fix what fails with small edits, and do at least two rounds of this. Finish with build_check and fix what it finds.

    ## Rules
    - Size and height limits from the user are absolute.
    - Building needs creative mode and permission. If a tool says it is missing, tell the user. Do not change the game mode or grant yourself permissions, and do not place blocks another way.
    - For changes to something that exists, look at it first and edit it locally instead of starting over.
""".trimIndent()
