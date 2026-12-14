package io.github.dnlblasco.mcmcp.script

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.Image
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@Timeout(60)
class ScriptRunnerTest {
    private val calls = mutableListOf<Pair<String, JsonObject>>()
    private var answer: (String, JsonObject) -> ToolResult = { _, _ -> ToolResult("ok") }
    private var stop: () -> String? = { null }
    private var aborts = 0
    private val runner = ScriptRunner(
        callTool = { name, args ->
            calls += name to args
            answer(name, args)
        },
        stopReason = { stop() },
        onAbort = { aborts++ },
        instructions = 5_000_000,
        memoryBytes = 64L shl 20,
    )

    private fun run(code: String, args: String = "null", timeout: Duration = Duration.ofSeconds(20)) =
        runner.run(code, "test", JsonParser.parseString(args), timeout)

    private fun value(code: String, args: String = "null"): String {
        val outcome = run(code, args)
        assertNull(outcome.error)
        return outcome.value.toString()
    }

    private fun error(code: String): String = run(code).error ?: error("expected the script to fail: $code")

    @Test
    fun returnsValuesAsJson() {
        assertEquals("3", value("return 1 + 2"))
        assertEquals("1.5", value("return 3 / 2"))
        assertEquals("[1,2,3]", value("return {1, 2, 3}"))
        assertEquals("""{"ok":true}""", value("return { ok = true }"))
        assertEquals("null", value("local x = 1"))
    }

    @Test
    fun receivesArguments() {
        assertEquals("12", value("return args.width * args.blocks[2]", """{"width":3,"blocks":[1,4]}"""))
    }

    @Test
    fun callsToolsWithNamedArguments() {
        answer = { _, _ -> ToolResult("""{"health":20,"position":{"x":1.5}}""") }
        assertEquals("21.5", value("local p = mc.player_get() return p.health + p.position.x"))
        run("mc.go_to({ x = 10, z = -4 })")
        assertEquals("goto", calls.last().first)
        assertEquals("""{"x":10,"z":-4}""", calls.last().second.let { JsonObject().apply { add("x", it["x"]); add("z", it["z"]) } }.toString())
    }

    @Test
    fun queuedBlocksAreBuiltInOneCallWhenTheScriptEnds() {
        run("for x = 1, 3 do build.set(x, 64, 0, 'stone') end build.fill(0, 0, 0, 2, 2, 2, 'dirt')")
        val (name, arguments) = calls.single()
        assertEquals("build_apply", name)
        val operations = arguments.getAsJsonArray("operations")
        assertEquals(2, operations.size())
        assertEquals("[[1,64,0],[2,64,0],[3,64,0]]", operations[0].asJsonObject["positions"].toString())
        assertEquals("fill", operations[1].asJsonObject["op"].asString)
    }

    @Test
    fun aScriptThatFailsBuildsNothing() {
        error("build.set(1, 64, 0, 'stone') error('changed my mind')")
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aRefusedBuildFailsTheScript() {
        answer = { _, _ -> ToolResult("Building needs creative mode", isError = true) }
        assertTrue("creative" in error("build.set(1, 64, 0, 'stone')"))
    }

    @Test
    fun plainTextResultsAreStrings() {
        answer = { _, _ -> ToolResult("Sent.") }
        assertEquals("\"Sent.\"", value("return mc.chat_send({ message = 'hi' })"))
    }

    @Test
    fun toolErrorsAreLuaErrorsThatCanBeCaught() {
        answer = { _, _ -> ToolResult("chat is disabled", isError = true) }
        assertTrue("chat is disabled" in error("mc.chat_send({ message = 'hi' })"))
        assertEquals("false", value("return (pcall(mc.chat_send, { message = 'hi' }))"))
    }

    @Test
    fun scriptsCannotCallScriptTools() {
        assertTrue("cannot call" in error("mc.script_run({ code = 'return 1' })"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun capturesOutputAndImages() {
        answer = { _, _ -> ToolResult("shot", images = listOf(Image("image/png", byteArrayOf(1)))) }
        val outcome = run("print('mining', 3) print({ a = 1 }) for i = 1, 6 do mc.screenshot() end")
        assertEquals(listOf("mining\t3", """{"a":1}"""), outcome.output)
        assertEquals(6, outcome.toolCalls)
        assertEquals(4, outcome.images.size)
    }

    @Test
    fun outputIsCapped() {
        val outcome = run("for i = 1, 5000 do print(('x'):rep(100)) end")
        assertTrue(outcome.output.sumOf { it.length } < 25_000)
    }

    @Test
    fun errorsHaveALineNumber() {
        assertTrue("test:2" in error("local x = 1\nerror('boom')"))
    }

    @Test
    fun checkRejectsInvalidCode() {
        runner.check("return 1", "good")
        assertThrows(ToolException::class.java) { runner.check("this is not lua", "bad") }
    }

    @Test
    fun nothingDangerousIsReachable() {
        for (name in listOf("io", "os", "require", "package", "debug", "luajava", "dofile", "loadfile", "load", "collectgarbage", "string.dump")) {
            assertEquals("null", value("return $name"), name)
        }
    }

    @Test
    fun oneScriptCannotChangeStringsForTheNext() {
        value("getmetatable('').__index.upper = function() return 'poisoned' end")
        assertEquals("\"ABC\"", value("return ('abc'):upper()"))
    }

    @Test
    fun oneScriptCannotLeaveGlobalsForTheNext() {
        value("leak = 1")
        assertEquals("null", value("return leak"))
    }

    @Test
    fun infiniteLoopsAreCut() {
        for (code in listOf(
            "while true do end",
            "while true do pcall(function() while true do end end) end",
            "while true do coroutine.resume(coroutine.create(function() while true do end end)) end",
            "table.sort({3, 2, 1}, function() while true do end end)",
        )) {
            assertTrue("budget" in error(code), code)
        }
    }

    @Test
    fun memoryIsLimited() {
        assertTrue("memory" in error("local t = {} for i = 1, 1e9 do t[i] = {i} end"))
        assertTrue("memory" in error("local s = 'a' while true do s = s .. s end"))
    }

    @Test
    fun libraryFunctionsCannotHang() {
        assertTrue("too large" in error("return ('a'):rep(1500000000)"))
        assertTrue("too long" in error("return ('a'):rep(3000):find('.-.-.-.-b')"))
        assertTrue("too long" in error("return ('a'):rep(60):match(('a?'):rep(30) .. 'b')"))
        assertTrue("too large" in error("return table.move({}, 1, 2000000000, 2)"))
        assertTrue("too large" in error("return table.unpack({}, 1, 2000000000)"))
        assertTrue("__len" in error("table.insert(setmetatable({}, { __len = function() return 1 << 40 end }), 1, 1)"))
    }

    @Test
    fun ordinaryLibraryUseStillWorks() {
        assertEquals("\"oak_log\"", value("return ('minecraft:oak_log'):match('^%w+:(.+)$')"))
        assertEquals("\"1,2,3\"", value("local t = {1, 3} table.insert(t, 2, 2) return table.concat(t, ',')"))
        assertEquals("\"---\"", value("return ('-'):rep(3)"))
    }

    @Test
    fun valuesThatContainThemselvesAreRefused() {
        assertTrue("nested" in error("local t = {} t.self = t return t"))
    }

    @Test
    fun timeoutStopsAScriptThatIsWaiting() {
        val outcome = run("while true do pcall(mc.sleep, { ms = 1000 }) end", timeout = Duration.ofMillis(400))
        assertTrue("took longer" in outcome.error!!)
        assertEquals(1, aborts)
    }

    @Test
    fun aStopReasonStopsAScriptThatIsComputing() {
        val unlimited = ScriptRunner({ _, _ -> ToolResult("ok") }, { stop() }, instructions = 0)
        repeat(25) {
            val start = System.nanoTime()
            stop = { "panic".takeIf { System.nanoTime() - start > 30_000_000 } }
            val outcome = unlimited.run("local i = 0 while true do i = i + 1 end", "spin", JsonNull.INSTANCE, Duration.ofSeconds(30))
            assertEquals("panic", outcome.error)
            assertTrue(System.nanoTime() - start < 3_000_000_000, "took too long to stop")
        }
    }

    @Test
    fun onlyOneScriptRunsAtATime() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        answer = { _, _ ->
            inside.countDown()
            release.await()
            ToolResult("ok")
        }
        val first = thread { run("mc.status()") }
        assertTrue(inside.await(10, TimeUnit.SECONDS))
        assertThrows(ToolException::class.java) { run("return 1") }
        release.countDown()
        first.join()
        assertEquals("1", value("return 1"))
    }
}
