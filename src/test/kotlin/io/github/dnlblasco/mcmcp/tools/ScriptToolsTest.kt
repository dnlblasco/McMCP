package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.Permissions
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.protocol.ToolResult
import io.github.dnlblasco.mcmcp.script.ScriptRunner
import io.github.dnlblasco.mcmcp.script.ScriptStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ScriptToolsTest {
    @TempDir
    lateinit var directory: Path

    private val tools by lazy {
        scriptTools(ScriptRunner({ _, _ -> ToolResult("ok") }), ScriptStore(directory.resolve("scripts"))).associateBy { it.name }
    }

    private fun call(tool: String, arguments: String) = tools.getValue(tool).call(JsonParser.parseString(arguments).asJsonObject)

    @Test
    fun savesListsRunsAndDeletes() {
        call("script_save", """{"name":"double","code":"-- Doubles args.\nreturn args * 2"}""")
        assertEquals("""{"scripts":[{"name":"double","description":"Doubles args."}]}""", call("script_list", "{}").text)
        assertEquals("""{"result":42,"tool_calls":0}""", call("script_run", """{"name":"double","args":21}""").text)
        call("script_delete", """{"name":"double"}""")
        assertEquals("""{"scripts":[]}""", call("script_list", "{}").text)
    }

    @Test
    fun aFailedScriptIsAnErrorThatKeepsItsOutput() {
        val result = call("script_run", """{"code":"print('got this far') error('boom')"}""")
        assertTrue(result.isError)
        assertTrue("boom" in result.text && "got this far" in result.text)
    }

    @Test
    fun invalidCodeIsNotSaved() {
        assertThrows(ToolException::class.java) { call("script_save", """{"name":"bad","code":"not lua at all"}""") }
        assertFalse(Files.exists(directory.resolve("scripts/bad.lua")))
    }

    @Test
    fun namesCannotLeaveTheScriptsFolder() {
        for (name in listOf("../escape", "a/b", "a\\\\b", "C:thing", "con", "")) {
            assertThrows(ToolException::class.java, { call("script_save", """{"name":"$name","code":"return 1"}""") }, name)
        }
    }

    @Test
    fun runNeedsExactlyOneSource() {
        assertThrows(ToolException::class.java) { call("script_run", "{}") }
        assertThrows(ToolException::class.java) { call("script_run", """{"code":"return 1","name":"x"}""") }
    }

    @Test
    fun scriptsAreAllowedByDefaultAndCanBeSwitchedOff() {
        for (tool in tools.keys) {
            assertNull(Permissions().denial(tool), tool)
            assertNotNull(Permissions(setOf("scripts")).denial(tool), tool)
        }
    }
}
