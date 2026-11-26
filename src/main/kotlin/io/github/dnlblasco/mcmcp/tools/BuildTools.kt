package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.builder.Box
import io.github.dnlblasco.mcmcp.builder.BuildSession
import io.github.dnlblasco.mcmcp.builder.Operations
import io.github.dnlblasco.mcmcp.builder.Pos
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult

private class BuildTool(
    override val name: String,
    override val description: String,
    override val inputSchema: JsonObject,
    override val controlsGame: Boolean,
    private val run: (JsonObject) -> ToolResult,
) : Tool {
    override fun call(arguments: JsonObject) = run(arguments)
}

internal fun JsonObject.position(key: String): Pos? {
    val value = get(key) ?: return null
    val parts = (value as? JsonArray)?.takeIf { it.size() == 3 }?.map { part ->
        part.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.intValueExact() }.getOrNull() }
    }
    if (parts == null || parts.any { it == null }) throw ToolException("'$key' must be [x, y, z] with whole numbers")
    return Pos(parts[0]!!, parts[1]!!, parts[2]!!)
}

internal fun JsonObject.positionProperty(name: String, description: String) = add(name, JsonObject().apply {
    addProperty("type", "array")
    addProperty("description", description)
    add("items", JsonObject().apply { addProperty("type", "integer") })
    addProperty("minItems", 3)
    addProperty("maxItems", 3)
})

private fun JsonObject.required(key: String) = string(key) ?: throw ToolException("'$key' is required for this action")

fun buildTools(session: BuildSession): List<Tool> = listOf(
    BuildTool(
        "build_apply",
        "Build in the world: places, replaces or removes many blocks in one call. For large constructions (houses, castles, " +
            "terrain, villages) read build_guide first. Requires the player to be in creative mode with permission to edit " +
            "(cheats in singleplayer, operator on a server). Every call can be undone with build_history. " +
            "For anything with loops or maths, use script_run and its `build` library instead of writing operations by hand.\n\n" +
            Operations.REFERENCE,
        schema(required = listOf("operations")) {
            add("operations", JsonObject().apply {
                addProperty("type", "array")
                addProperty("description", "Operations to apply in order, as described above. They are applied together and undone together.")
                add("items", JsonObject().apply { addProperty("type", "object") })
            })
            property("label", "string", "Short description of this edit, shown in the undo history.")
            property("replace_block_entities", "boolean", "Also overwrite blocks that hold data, such as chests with items (default false). Only if the user wants that.")
        },
        controlsGame = true,
    ) { arguments ->
        val operations = arguments.get("operations") as? JsonArray ?: throw ToolException("'operations' must be a list")
        val result = session.apply(operations, arguments.string("label") ?: "build", arguments.boolean("replace_block_entities", false))
        ToolResult(result.toString(), isError = result.has("interrupted"))
    },
    BuildTool(
        "build_history",
        "Undo and redo builds in this world, and save or return to named checkpoints. Make a checkpoint before trying " +
            "something you might not keep. History covers what was done with the build tools since the game was started.",
        schema(required = listOf("action")) {
            property("action", "string", "What to do.", options = listOf("list", "undo", "redo", "checkpoint", "revert"))
            property("name", "string", "Checkpoint name, for checkpoint and revert.")
        },
        controlsGame = true,
    ) { arguments ->
        val result = when (arguments.string("action")) {
            "list" -> session.history()
            "undo" -> session.undo()
            "redo" -> session.redo()
            "checkpoint" -> session.checkpoint(arguments.required("name"))
            "revert" -> session.revert(arguments.required("name"))
            else -> throw ToolException("'action' must be list, undo, redo, checkpoint or revert")
        }
        ToolResult(result.toString(), isError = result.has("interrupted"))
    },
    BuildTool(
        "build_components",
        "Work with the named parts of a build (the 'component' given to build operations): list them with their bounds, " +
            "move one, or remove one to rebuild it.",
        schema(required = listOf("action")) {
            property("action", "string", "What to do.", options = listOf("list", "move", "remove"))
            property("name", "string", "Component name, for move and remove.")
            positionProperty("offset", "[dx, dy, dz] to move the component by.")
        },
        controlsGame = true,
    ) { arguments ->
        val result = when (arguments.string("action")) {
            "list" -> session.components()
            "move" -> session.moveComponent(arguments.required("name"), arguments.position("offset") ?: throw ToolException("'offset' is required to move a component"))
            "remove" -> session.removeComponent(arguments.required("name"))
            else -> throw ToolException("'action' must be list, move or remove")
        }
        ToolResult(result.toString(), isError = result.has("interrupted"))
    },
    BuildTool(
        "build_protect",
        "Regions that the build tools must not change, for example something the user built and wants kept. A build " +
            "that would touch one is refused as a whole.",
        schema(required = listOf("action")) {
            property("action", "string", "What to do.", options = listOf("list", "add", "remove"))
            property("name", "string", "Name of the region, for add and remove.")
            positionProperty("from", "One corner, for add.")
            positionProperty("to", "The opposite corner, for add.")
        },
        controlsGame = true,
    ) { arguments ->
        val result = when (arguments.string("action")) {
            "list" -> session.protections()
            "add" -> session.protect(
                arguments.required("name"),
                Box.of(arguments.position("from") ?: throw ToolException("'from' is required"), arguments.position("to") ?: throw ToolException("'to' is required")),
            )
            "remove" -> session.unprotect(arguments.required("name"))
            else -> throw ToolException("'action' must be list, add or remove")
        }
        ToolResult(result.toString())
    },
)
