package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.Tool
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import io.github.dnlblasco.mcmcp.script.ScriptRunner
import io.github.dnlblasco.mcmcp.script.ScriptStore
import java.time.Duration

private class ScriptTool(
    override val name: String,
    override val description: String,
    override val inputSchema: JsonObject,
    override val controlsGame: Boolean,
    private val run: (JsonObject) -> ToolResult,
) : Tool {
    override fun call(arguments: JsonObject) = run(arguments)
}

private val RUN_DESCRIPTION = """
    Run a Lua script that drives the game, to do many steps in one call: loops, conditions, building, farming.
    Pass either 'code' or the 'name' of a saved script.

    Inside the script:
    - Every other McMCP tool is a function on `mc` that takes a table of the same arguments: mc.player_get(), mc.look_at({ x = 10, y = 64, z = -3 }).
      `goto` is a reserved word in Lua, so that tool is mc.go_to(...).
    - A tool that answers with JSON returns a table, otherwise a string. A tool that fails raises a Lua error; use pcall to handle it.
    - mc.sleep({ ms = 500 }) waits.
    - `args` holds the value passed as 'args'.
    - print(...) output and the value the script returns are sent back to you. Images from tools such as mc.screenshot() are attached (the last 4).
    - Available: string, table, math, utf8, coroutine. There is no io, os, require or load.

    For building, use the `build` library. It queues blocks and places them all at once, as one undoable edit, when you call
    build.commit("label") or when the script ends without an error:
      build.set(x, y, z, "stone")   build.fill(x1, y1, z1, x2, y2, z2, "stone")   build.clear(x1, y1, z1, x2, y2, z2)
      build.walls(x1, y1, z1, x2, y2, z2, "stone")   build.line(x1, y1, z1, x2, y2, z2, "oak_log[axis=x]")
      build.op({ op = "ellipsoid", center = {0, 80, 0}, rx = 6, ry = 4, rz = 6, block = "oak_leaves" })   -- any build_apply operation
      build.component = "west_tower"   -- names the blocks queued from here on; set it to nil to stop
    Use fill and op for volumes, and set for detail.

    One script runs at a time. It is stopped if it times out, computes for too long, or the player presses the panic key.
    Save scripts worth reusing with script_save, and check script_list before writing a new one.
""".trimIndent()

fun scriptTools(runner: ScriptRunner, store: ScriptStore): List<Tool> = listOf(
    ScriptTool(
        "script_run",
        RUN_DESCRIPTION,
        JsonObject().also { root ->
            schema {
                property("code", "string", "Lua source to run.")
                property("name", "string", "Name of a saved script to run, instead of 'code'.")
                add("args", JsonObject().apply { addProperty("description", "Any JSON value. The script reads it as the global `args`.") })
                property("timeout_seconds", "integer", "Stop the script after this many seconds. Default 120.", range = 1..600)
            }.entrySet().forEach { (key, value) -> root.add(key, value) }
        },
        controlsGame = true,
    ) { arguments ->
        val code = arguments.string("code")
        val name = arguments.string("name")
        if ((code == null) == (name == null)) throw ToolException("Pass exactly one of 'code' or 'name'.")
        val outcome = runner.run(
            code = code ?: store.read(name!!),
            name = name ?: "script",
            args = arguments.get("args") ?: JsonNull.INSTANCE,
            timeout = Duration.ofSeconds(arguments.int("timeout_seconds", 120, 1..600).toLong()),
        )
        val report = JsonObject().apply {
            if (outcome.error == null) add("result", outcome.value) else addProperty("error", outcome.error)
            if (outcome.output.isNotEmpty()) add("output", JsonArray().apply { outcome.output.forEach(::add) })
            addProperty("tool_calls", outcome.toolCalls)
        }
        ToolResult(report.toString(), isError = outcome.error != null, images = outcome.images)
    },
    ScriptTool(
        "script_save",
        "Save a Lua script under a name, so it can be run later with script_run, also in future sessions. " +
            "Replaces the script if the name exists. Start it with a '--' comment saying what it does and which args it takes: " +
            "that line is what script_list shows. See script_run for what scripts can do.",
        schema(required = listOf("name", "code")) {
            property("name", "string", "Lowercase letters, digits, '_' and '-'. For example chop_trees.")
            property("code", "string", "Lua source.")
        },
        controlsGame = true,
    ) { arguments ->
        val name = arguments.string("name") ?: throw ToolException("'name' is required")
        val code = arguments.string("code") ?: throw ToolException("'code' is required")
        runner.check(code, name)
        ToolResult(if (store.save(name, code)) "Replaced the script '$name'." else "Saved the script '$name'.")
    },
    ScriptTool(
        "script_list",
        "List the saved Lua scripts with their descriptions, or read the source of one by passing its name.",
        schema { property("name", "string", "Return the source code of this script.") },
        controlsGame = false,
    ) { arguments ->
        val name = arguments.string("name")
        if (name != null) return@ScriptTool ToolResult(store.read(name))
        val scripts = JsonArray()
        for (saved in store.names()) {
            scripts.add(JsonObject().apply {
                addProperty("name", saved)
                val first = runCatching { store.read(saved) }.getOrNull()?.lineSequence()?.firstOrNull()?.trim().orEmpty()
                if (first.startsWith("--")) addProperty("description", first.trimStart('-').trim().take(300))
            })
        }
        ToolResult(JsonObject().apply { add("scripts", scripts) }.toString())
    },
    ScriptTool(
        "script_delete",
        "Delete a saved Lua script.",
        schema(required = listOf("name")) { property("name", "string", "Name of the script to delete.") },
        controlsGame = true,
    ) { arguments ->
        val name = arguments.string("name") ?: throw ToolException("'name' is required")
        store.delete(name)
        ToolResult("Deleted the script '$name'.")
    },
)
