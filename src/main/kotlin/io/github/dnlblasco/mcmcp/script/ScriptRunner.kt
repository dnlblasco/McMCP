package io.github.dnlblasco.mcmcp.script

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.Image
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class ScriptOutcome(
    val value: JsonElement,
    /** Why the script did not finish, or null if it did. */
    val error: String?,
    val output: List<String>,
    val toolCalls: Int,
    val images: List<Image>,
)

/** Runs Lua scripts, one at a time, on a thread of their own. */
class ScriptRunner(
    /** Calls the MCP tool with that name, with the same checks as a call from a client. */
    private val callTool: (String, JsonObject) -> ToolResult,
    /** Why scripts must not keep running right now, or null if they can. Polled while a script runs. */
    private val stopReason: () -> String? = { null },
    /** Called when a script is stopped from outside, to cancel whatever it left running in the game. */
    private val onAbort: () -> Unit = {},
    private val instructions: Long = 50_000_000,
    private val memoryBytes: Long = 128L shl 20,
) {
    private val busy = AtomicBoolean()

    /** Throws [ToolException] if [code] is not valid Lua. */
    fun check(code: String, name: String) = exclusively {
        try {
            sandbox(JsonNull.INSTANCE, {}, { _, _ -> JsonNull.INSTANCE }).compile(code, name)
        } catch (e: LuaFailure) {
            throw ToolException(e.message.orEmpty())
        }
    }

    fun run(code: String, name: String, args: JsonElement, timeout: Duration): ScriptOutcome = exclusively {
        stopReason()?.let { throw ToolException(it) }

        val output = mutableListOf<String>()
        var outputChars = 0
        val images = ArrayDeque<Image>()
        var toolCalls = 0
        val aborted = AtomicReference<String?>()

        fun print(line: String) = synchronized(output) {
            if (outputChars > MAX_OUTPUT_CHARS) return@synchronized
            outputChars += line.length + 1
            output += if (outputChars > MAX_OUTPUT_CHARS) "(more output was dropped)" else line
        }

        fun host(tool: String, arguments: JsonObject): JsonElement {
            aborted.get()?.let { throw LuaFailure(it) }
            if (tool == "sleep") {
                val millis = arguments.get("ms")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
                    ?: throw LuaFailure("mc.sleep takes a number of milliseconds, like mc.sleep({ ms = 500 })")
                val end = System.nanoTime() + millis.coerceIn(0, 600_000) * 1_000_000
                while (System.nanoTime() < end) {
                    aborted.get()?.let { throw LuaFailure(it) }
                    Thread.sleep(10)
                }
                return JsonNull.INSTANCE
            }
            if (tool.startsWith("script_")) throw LuaFailure("Scripts cannot call $tool.")
            toolCalls++
            val result = callTool(ALIASES[tool] ?: tool, arguments)
            if (result.isError) throw LuaFailure("$tool: ${result.text}")
            for (image in result.images) {
                images.addLast(image)
                if (images.size > MAX_IMAGES) images.removeFirst()
            }
            return structured(result.text)
        }

        val sandbox = sandbox(args, ::print, ::host)
        var value: JsonElement = JsonNull.INSTANCE
        var error: String? = null
        val worker = thread(name = "McMCP-Script", isDaemon = true) {
            try {
                value = sandbox.run(code, name)
            } catch (e: LuaFailure) {
                error = e.message
            } catch (e: Throwable) {
                error = "the script crashed (${e.javaClass.simpleName})"
            }
        }

        val deadline = System.nanoTime() + timeout.toNanos()
        var abortedAt = 0L
        while (worker.isAlive) {
            if (aborted.get() == null) {
                val reason = stopReason()
                    ?: "The script took longer than ${timeout.toSeconds()} seconds and was stopped.".takeIf { System.nanoTime() > deadline }
                if (reason != null) {
                    aborted.set(reason)
                    abortedAt = System.nanoTime()
                    runCatching(onAbort)
                }
            } else if (System.nanoTime() - abortedAt > ABANDON_NANOS) {
                break
            }
            if (aborted.get() != null) sandbox.interrupt()
            worker.join(5)
        }

        synchronized(output) {
            ScriptOutcome(value, aborted.get() ?: error, output.toList(), toolCalls, images.toList())
        }
    }

    private fun sandbox(args: JsonElement, print: (String) -> Unit, host: (String, JsonObject) -> JsonElement) =
        LuaSandbox(args, instructions, memoryBytes, print, host)

    private fun <T> exclusively(block: () -> T): T {
        if (!busy.compareAndSet(false, true)) throw ToolException("Another script is running. Wait for it to finish.")
        try {
            return block()
        } finally {
            busy.set(false)
        }
    }

    /** Most tools answer with JSON, which scripts get as a table. The rest answer with plain text. */
    private fun structured(text: String): JsonElement {
        val trimmed = text.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching { return JsonParser.parseString(trimmed) }
        }
        return com.google.gson.JsonPrimitive(text)
    }

    private companion object {
        const val MAX_OUTPUT_CHARS = 20_000
        const val MAX_IMAGES = 4

        /** Tools whose name is a reserved word in Lua. */
        val ALIASES = mapOf("go_to" to "goto")
        const val ABANDON_NANOS = 5_000_000_000L
    }
}
