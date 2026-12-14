package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult

fun interface Walker {
    fun goTo(x: Int, y: Int?, z: Int, range: Int, timeoutSeconds: Int): JsonObject
}

class GotoTool(private val walker: Walker) : Tool {
    override val name = "goto"
    override val controlsGame = true
    override val description =
        "Walk the player to a block position, finding the way around obstacles, climbing one block steps and avoiding " +
            "lava, water and drops of more than three blocks. Prefer this to move for anything further than a couple of " +
            "blocks. It does not break or place blocks and does not swim. To reach something solid, such as a tree or a " +
            "chest, pass range 2 or 3 to stop next to it. Returns whether the player arrived and, if not, why: it stops " +
            "early if the player takes damage or a screen opens. Can be cancelled with release_all."
    override val inputSchema = schema(required = listOf("x", "z")) {
        property("x", "integer", "Destination block X.", COORDINATE)
        property("y", "integer", "Destination height of the player's feet. Omit to accept any height.", COORDINATE)
        property("z", "integer", "Destination block Z.", COORDINATE)
        property("range", "integer", "Stop within this many blocks of the destination (default 0, the exact column).", RANGE)
        property("timeout", "integer", "Give up after this many seconds (default 60).", TIMEOUT)
    }

    override fun call(arguments: JsonObject): ToolResult {
        for (key in listOf("x", "z")) if (arguments.get(key) == null) throw ToolException("'$key' is required")
        val result = walker.goTo(
            arguments.int("x", 0, COORDINATE),
            if (arguments.has("y")) arguments.int("y", 0, COORDINATE) else null,
            arguments.int("z", 0, COORDINATE),
            arguments.int("range", 0, RANGE),
            arguments.int("timeout", 60, TIMEOUT),
        )
        return ToolResult(result.toString())
    }

    private companion object {
        val COORDINATE = -30_000_000..30_000_000
        val RANGE = 0..32
        val TIMEOUT = 5..180
    }
}
