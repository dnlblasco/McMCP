package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult

/** Simulated player input. Implemented once per family of Minecraft versions. */
interface Input {
    fun move(direction: String, durationMs: Int, sprint: Boolean, jump: Boolean, sneak: Boolean): JsonObject
    fun look(yaw: Double, pitch: Double, relative: Boolean): JsonObject
    fun lookAt(x: Double, y: Double, z: Double): JsonObject
    fun lookAtEntity(id: Int): JsonObject
    fun click(button: String, holdMs: Int): JsonObject
    fun selectHotbar(slot: Int): JsonObject
    fun pressKey(action: String?, keyName: String?, holdMs: Int): JsonObject
    fun releaseAll(): JsonObject
}

private class InputTool(
    override val name: String,
    override val description: String,
    override val inputSchema: JsonObject,
    override val controlsGame: Boolean = true,
    private val run: (JsonObject) -> JsonObject,
) : Tool {
    override fun call(arguments: JsonObject) = ToolResult(run(arguments).toString())
}

internal fun JsonObject.double(key: String): Double? {
    val value = get(key) ?: return null
    val number = value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
    if (number == null || !number.isFinite()) throw ToolException("'$key' must be a number")
    return number
}

private val DIRECTIONS = listOf("forward", "back", "left", "right")
private val BUTTONS = listOf("left", "right", "middle")
private val MOVE_RANGE = 50..10_000
private val HOLD_RANGE = 0..30_000

fun inputTools(input: Input): List<Tool> = listOf(
    InputTool(
        "move",
        "Hold a movement key for a while, relative to where the player is looking, and return the start and end " +
            "position. Walking covers about 4.3 blocks per second, sprinting about 5.6. Aim first with look or look_at. " +
            "There is no pathfinding: use jump=true to climb one block steps.",
        schema(required = listOf("direction", "duration_ms")) {
            property("direction", "string", "Direction relative to the player's facing.", options = DIRECTIONS)
            property("duration_ms", "integer", "How long to hold the key, in milliseconds.", MOVE_RANGE)
            property("sprint", "boolean", "Also hold sprint.")
            property("jump", "boolean", "Also hold jump.")
            property("sneak", "boolean", "Also hold sneak.")
        },
    ) { args ->
        val direction = args.string("direction") ?: throw ToolException("'direction' is required")
        if (args.get("duration_ms") == null) throw ToolException("'duration_ms' is required")
        input.move(
            direction,
            args.int("duration_ms", 500, MOVE_RANGE),
            args.boolean("sprint", false),
            args.boolean("jump", false),
            args.boolean("sneak", false),
        )
    },
    InputTool(
        "look",
        "Turn the player's camera and return what is under the crosshair afterwards. Yaw 0 is south (+Z), 90 west (-X), " +
            "180 north (-Z), -90 east (+X). Pitch -90 is straight up, 90 straight down.",
        schema(required = listOf("yaw", "pitch")) {
            property("yaw", "number", "Horizontal angle in degrees.")
            property("pitch", "number", "Vertical angle in degrees.")
            property("relative", "boolean", "Add the angles to the current rotation instead of setting them (default false).")
        },
    ) { args ->
        input.look(
            args.double("yaw") ?: throw ToolException("'yaw' is required"),
            args.double("pitch") ?: throw ToolException("'pitch' is required"),
            args.boolean("relative", false),
        )
    },
    InputTool(
        "look_at",
        "Point the player's camera at world coordinates or at an entity, and return what is under the crosshair " +
            "afterwards. To aim at the center of a block add 0.5 to each of its coordinates.",
        schema {
            property("x", "number", "Target X.")
            property("y", "number", "Target Y.")
            property("z", "number", "Target Z.")
            property("entity_id", "integer", "Look at this entity (from world_look) instead of coordinates.")
        },
    ) { args ->
        val entity = args.long("entity_id", 0..Int.MAX_VALUE.toLong())
        val coordinates = listOf(args.double("x"), args.double("y"), args.double("z"))
        when {
            entity != null && coordinates.all { it == null } -> input.lookAtEntity(entity.toInt())
            entity == null && coordinates.none { it == null } -> input.lookAt(coordinates[0]!!, coordinates[1]!!, coordinates[2]!!)
            else -> throw ToolException("Pass either x, y and z, or entity_id")
        }
    },
    InputTool(
        "click",
        "Click a mouse button in the world, at whatever is under the crosshair. Left attacks or mines, right uses or " +
            "places, middle picks the block. To mine a block, aim at it and hold left: the click ends early as soon " +
            "as the block breaks, so a generous hold_ms is fine.",
        schema(required = listOf("button")) {
            property("button", "string", "Mouse button.", options = BUTTONS)
            property("hold_ms", "integer", "How long to keep the button down, in milliseconds (default: a single click).", HOLD_RANGE)
        },
    ) { args ->
        input.click(args.string("button") ?: throw ToolException("'button' is required"), args.int("hold_ms", 0, HOLD_RANGE))
    },
    InputTool(
        "hotbar_select",
        "Select a hotbar slot and return the item now in the player's hand.",
        schema(required = listOf("slot")) { property("slot", "integer", "Hotbar slot, 0 (leftmost) to 8.", 0..8) },
    ) { args ->
        if (args.get("slot") == null) throw ToolException("'slot' is required")
        input.selectHotbar(args.int("slot", 0, 0..8))
    },
    InputTool(
        "key_press",
        "Press a key that is bound to a game action, optionally holding it. Pass either the action or the key. " +
            "Only works while no menu is open. The key key.keyboard.escape opens the game menu, which also pauses " +
            "singleplayer worlds: useful to stop time while thinking. Close it with screen_close.",
        schema {
            property("action", "string", "Key mapping id, for example key.jump, key.drop or key.inventory.")
            property("key", "string", "Physical key id, for example key.keyboard.e or key.keyboard.space.")
            property("hold_ms", "integer", "How long to keep the key down, in milliseconds (default: a single press).", HOLD_RANGE)
        },
    ) { args -> input.pressKey(args.string("action"), args.string("key"), args.int("hold_ms", 0, HOLD_RANGE)) },
    InputTool(
        "release_all",
        "Release every held key and cancel the action in progress, if any.",
        schema(),
        controlsGame = false,
    ) { input.releaseAll() },
)
