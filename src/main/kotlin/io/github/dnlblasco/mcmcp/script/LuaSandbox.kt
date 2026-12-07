package io.github.dnlblasco.mcmcp.script

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import net.blueva.luak.Budget
import net.blueva.luak.Globals
import net.blueva.luak.LoadState
import net.blueva.luak.LuaError
import net.blueva.luak.LuaString
import net.blueva.luak.LuaTable
import net.blueva.luak.LuaValue
import net.blueva.luak.Varargs
import net.blueva.luak.compiler.LuaC
import net.blueva.luak.lib.BaseLib
import net.blueva.luak.lib.CoroutineLib
import net.blueva.luak.lib.MathLib
import net.blueva.luak.lib.StringLib
import net.blueva.luak.lib.TableLib
import net.blueva.luak.lib.Utf8Lib
import net.blueva.luak.lib.VarArgFunction
import kotlin.math.pow

/**
 * A Lua state with no access to files, processes, Java or other code. This is the only place that knows about Luak.
 *
 * Luak keeps the metatable of strings in a static, so only one sandbox may be in use at a time.
 */
internal class LuaSandbox(
    args: JsonElement,
    instructions: Long,
    memoryBytes: Long,
    private val print: (String) -> Unit,
    /** Handles `mc.<name>(arguments)`. Throws [LuaFailure] to raise an error in the script. */
    private val host: (name: String, arguments: JsonObject) -> JsonElement,
) {
    private val globals = Globals()
    private val budget = Budget().also { it.instructions = instructions }

    /** Sends whatever the script queued with the `build` library and has not committed itself. */
    private val commitBuild: LuaValue

    init {
        // Created again by StringLib, so nothing a previous script did to it survives.
        LuaString.s_metatable = null
        listOf(BaseLib(), TableLib(), StringLib(), CoroutineLib(), MathLib(), Utf8Lib()).forEach { globals.load(it) }
        LoadState.install(globals)
        LuaC.install(globals)

        for (name in listOf("dofile", "loadfile", "load", "collectgarbage")) globals.set(name, LuaValue.NIL)
        val string = globals.get("string")!!
        string.set("dump", LuaValue.NIL)
        limitLibraryLoops(string, globals.get("table")!!)

        globals.set("print", function { values ->
            print((1..values.narg()).joinToString("\t") { display(values.arg(it)!!) })
            LuaValue.NIL
        })
        globals.set("warn", function { values ->
            print((1..values.narg()).joinToString("") { display(values.arg(it)!!) })
            LuaValue.NIL
        })
        globals.set("args", toLua(args))

        val mc = LuaTable()
        val meta = LuaTable()
        meta.set("__index", function { lookup ->
            val name = lookup.arg(2)!!.tojstring()!!
            function { values ->
                val first = values.arg(1)!!
                val arguments = when {
                    first.isnil() -> JsonObject()
                    first.istable() -> toJson(first).let {
                        when {
                            it is JsonObject -> it
                            it is JsonArray && it.size() == 0 -> JsonObject()
                            else -> fail("mc.$name takes a table with named arguments, like mc.$name({ key = value })")
                        }
                    }
                    else -> fail("mc.$name takes a table with named arguments, like mc.$name({ key = value })")
                }
                try {
                    toLua(host(name, arguments))
                } catch (e: LuaFailure) {
                    fail(e.message.orEmpty())
                }
            }
        })
        mc.setmetatable(meta)
        globals.set("mc", mc)
        globals.load(BUILD_LIBRARY, "@build")!!.call()
        commitBuild = globals.get("build")!!.get("commit")!!

        globals.textonly = true
        globals.budget = budget
        globals.memoryceiling = memoryBytes
    }

    /** Compiles [code] without running it. Throws [LuaFailure] if it is not valid Lua. */
    fun compile(code: String, name: String) {
        load(code, name)
    }

    /** Runs [code] and returns the first value it returns. Throws [LuaFailure] if it fails. */
    fun run(code: String, name: String): JsonElement {
        val chunk = load(code, name)
        return try {
            val result = toJson(chunk.invoke(LuaValue.NONE as Varargs).arg(1)!!)
            commitBuild.call()
            result
        } catch (e: LuaError) {
            throw LuaFailure(e.message ?: "the script failed")
        } catch (e: StackOverflowError) {
            throw LuaFailure("stack overflow")
        }
    }

    /**
     * Asks the running script to stop. Safe to call from another thread, but a single call can be lost to a race
     * with the interpreter's own countdown, so callers repeat it until the script has ended.
     */
    fun interrupt() = budget.interrupt()

    private fun load(code: String, name: String): LuaValue = try {
        globals.load(code, "@$name")!!
    } catch (e: LuaError) {
        throw LuaFailure(e.message ?: "the script could not be compiled")
    }

    /**
     * The instruction budget only counts Lua instructions, so the library functions that can loop for a very long
     * time on their own are refused arguments that would make them do so.
     */
    private fun limitLibraryLoops(string: LuaValue, table: LuaValue) {
        guard(string, "rep") {
            val count = it.arg(2)!!.todouble()
            val separator = it.arg(3)!!.let { value -> if (value.isnil()) 0 else value.tojstring()!!.length }
            val size = it.arg(1)!!.tojstring()!!.length + separator
            if (count > MAX_ITEMS || count * size > MAX_ITEMS) fail("string.rep result is too large")
        }
        for (name in listOf("find", "match", "gmatch", "gsub")) {
            guard(string, name) {
                val plain = name == "find" && it.arg(4)!!.toboolean()
                val quantifiers = it.arg(2)!!.tojstring()!!.count { char -> char in "*+-?" }
                val length = it.arg(1)!!.tojstring()!!.length + 2.0
                if (!plain && quantifiers > 0 && length.pow(minOf(quantifiers, 40) + 1) > MAX_PATTERN_STEPS) {
                    fail("this pattern could take too long on a string this long, use a simpler pattern or a shorter string")
                }
            }
        }
        guard(table, "move") { checkRange(it.arg(2)!!.todouble(), it.arg(3)!!.todouble()) }
        guard(table, "unpack") {
            val last = it.arg(3)!!.let { value -> if (value.isnil()) length(it.arg(1)!!) else value.todouble() }
            checkRange(it.arg(2)!!.let { value -> if (value.isnil()) 1.0 else value.todouble() }, last)
        }
        guard(table, "concat") {
            val last = it.arg(4)!!.let { value -> if (value.isnil()) length(it.arg(1)!!) else value.todouble() }
            checkRange(it.arg(3)!!.let { value -> if (value.isnil()) 1.0 else value.todouble() }, last)
        }
        for (name in listOf("insert", "remove", "sort")) guard(table, name) { checkRange(1.0, length(it.arg(1)!!)) }
    }

    private fun length(value: LuaValue): Double {
        val meta = value.getmetatable()
        if (meta != null && !meta.get("__len")!!.isnil()) fail("table functions do not accept tables with a __len metamethod")
        return if (value.istable()) value.rawlen().toDouble() else 0.0
    }

    private fun checkRange(first: Double, last: Double) {
        if (last - first > MAX_ITEMS) fail("the range is too large for a table function")
    }

    private fun guard(table: LuaValue, name: String, check: (Varargs) -> Unit) {
        val real = table.get(name)!!
        table.set(name, object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                check(args)
                return real.invoke(args)!!
            }
        })
    }

    private fun function(body: (Varargs) -> LuaValue) = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs = body(args)
    }

    private fun display(value: LuaValue): String =
        if (value.istable()) runCatching { toJson(value).toString() }.getOrDefault("table") else value.tojstring()!!

    private fun fail(message: String): Nothing = throw LuaError(message)

    private fun toLua(json: JsonElement): LuaValue = when (json) {
        is JsonObject -> LuaTable().also { table -> json.entrySet().forEach { (key, value) -> table.set(key, toLua(value)) } }
        is JsonArray -> LuaTable().also { table -> json.forEachIndexed { index, value -> table.set(index + 1, toLua(value)) } }
        is JsonPrimitive -> when {
            json.isBoolean -> LuaValue.valueOf(json.asBoolean)
            json.isString -> LuaValue.valueOf(json.asString)
            else -> json.asBigDecimal.let { number ->
                val whole = runCatching { number.intValueExact() }.getOrNull()
                if (whole != null) LuaValue.valueOf(whole) else LuaValue.valueOf(number.toDouble())
            }
        }!!
        else -> LuaValue.NIL!!
    }

    private fun toJson(value: LuaValue, depth: Int = 0): JsonElement {
        if (depth > 32) fail("the value is nested too deeply (or contains itself)")
        return when {
            value.isnil() -> JsonNull.INSTANCE
            value.type() == LuaValue.TBOOLEAN -> JsonPrimitive(value.toboolean())
            value.type() == LuaValue.TNUMBER -> {
                val number = value.todouble()
                when {
                    !number.isFinite() -> JsonPrimitive(number.toString())
                    number % 1.0 == 0.0 && kotlin.math.abs(number) < 9e15 -> JsonPrimitive(number.toLong())
                    else -> JsonPrimitive(number)
                }
            }
            value.istable() -> tableToJson(value, depth)
            else -> JsonPrimitive(value.tojstring())
        }
    }

    private fun tableToJson(table: LuaValue, depth: Int): JsonElement {
        val entries = mutableListOf<Pair<LuaValue, LuaValue>>()
        var key: LuaValue = LuaValue.NIL!!
        while (true) {
            val next = (table as LuaTable).next(key)!!
            key = next.arg(1)!!
            if (key.isnil()) break
            entries += key to next.arg(2)!!
        }
        val isList = entries.map { (k, _) -> k.takeIf { it.type() == LuaValue.TNUMBER }?.todouble() }.toSet() ==
            (1..entries.size).map { it.toDouble() }.toSet()
        return if (isList) {
            JsonArray().also { array ->
                entries.sortedBy { it.first.todouble() }.forEach { array.add(toJson(it.second, depth + 1)) }
            }
        } else {
            JsonObject().also { json -> entries.forEach { (k, v) -> json.add(k.tojstring(), toJson(v, depth + 1)) } }
        }
    }

    private companion object {
        const val MAX_ITEMS = 1_000_000.0
        const val MAX_PATTERN_STEPS = 5e7

        /** Collects build operations in Lua and hands them to build_apply in one call. */
        val BUILD_LIBRARY = """
            local ops, n = {}, 0
            local floor = math.floor
            local function add(op)
                if op.component == nil then op.component = build.component end
                n = n + 1
                ops[n] = op
            end
            local function at(x, y, z) return { floor(x), floor(y), floor(z) } end

            build = {}
            function build.set(x, y, z, block)
                local last = ops[n]
                if last and last.op == "blocks" and last.block == block and last.component == build.component then
                    last.positions[#last.positions + 1] = at(x, y, z)
                else
                    add({ op = "blocks", block = block, positions = { at(x, y, z) } })
                end
            end
            function build.op(operation) add(operation) end
            function build.fill(x1, y1, z1, x2, y2, z2, block)
                add({ op = "fill", from = at(x1, y1, z1), to = at(x2, y2, z2), block = block })
            end
            function build.clear(x1, y1, z1, x2, y2, z2)
                add({ op = "clear", from = at(x1, y1, z1), to = at(x2, y2, z2) })
            end
            function build.walls(x1, y1, z1, x2, y2, z2, block)
                add({ op = "walls", from = at(x1, y1, z1), to = at(x2, y2, z2), block = block })
            end
            function build.line(x1, y1, z1, x2, y2, z2, block)
                add({ op = "line", from = at(x1, y1, z1), to = at(x2, y2, z2), block = block })
            end
            function build.commit(label)
                if n == 0 then return nil end
                local batch = ops
                ops, n = {}, 0
                return mc.build_apply({ operations = batch, label = label })
            end
        """.trimIndent()
    }
}

/** A script error, with a message meant for whoever wrote the script. */
class LuaFailure(message: String) : Exception(message)
