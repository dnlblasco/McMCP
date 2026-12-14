package io.github.dnlblasco.mcmcp.builder

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

/** Turns build operations, as described to clients in [REFERENCE], into block changes on a [BlockPlan]. */
object Operations {
    val REFERENCE = """
        Coordinates are absolute world block positions [x, y, z]. y is up, north is -z, east is +x. Regions include both corners.
        Blocks are ids with optional states: "stone_bricks", "oak_stairs[facing=north,half=top]".
        Every operation is an object with "op" and these fields:
        - set: pos, block
        - blocks: block, positions (list of [x,y,z]); many single blocks of the same kind
        - fill: from, to, block, keep? (true = only replace air)
        - clear: from, to
        - replace: from, to, match, with. Without states in "with", the states of each replaced block are kept (stairs keep their facing)
        - hollow_box: from, to, block, top? (default true), bottom? (default true), clear_inside? (default true)
        - walls: from, to, block; the four vertical sides only
        - line: from, to, block
        - cylinder: center (bottom middle), radius, height, block, hollow?
        - ellipsoid: center, rx, ry, rz, block, hollow?, keep?; domes, canopies, hills, boulders, islands
        - scatter: from, to, blocks ([{block, weight?}]), density? (0..1, default 0.2), only? (list of block ids), surface_only?, place_above?, seed?; weathering and variety
        - gable_roof: from, to (footprint at eave height), ridge ("x" or "z"), material (family with stairs and slab, like "spruce"), overhang? (0..3), gable_block? (fills the triangular ends)
        - door: pos (lower half), facing, material? (default oak), hinge?
        - transform: from, to, how (translate, mirror_x, mirror_z, rotate_90, rotate_180, rotate_270), offset? ([x,y,z]), move? (true = clear the source); copies a region, turning stairs, doors and the like with it
        Any operation can also have "component": a snake_case name (west_tower, main_roof) for the blocks it places, to move or remove them later.
    """.trimIndent()

    /** Applies every operation in order. Throws [ToolException] naming the first one that is invalid. */
    fun apply(operations: JsonArray, plan: BlockPlan) {
        operations.forEachIndexed { index, element ->
            val op = element as? JsonObject ?: throw ToolException("operations[$index] must be an object with an 'op' field.")
            val fields = Fields(op, index)
            plan.component = fields.optionalString("component")?.also {
                if (!COMPONENT_NAME.matches(it)) fields.fail("'component' must be snake_case, up to 60 characters")
            }
            run(fields, plan)
        }
        plan.component = null
    }

    private fun run(f: Fields, plan: BlockPlan) {
        when (val kind = f.string("op")) {
            "set" -> plan.set(f.pos("pos"), f.block("block"))
            "blocks" -> {
                val block = f.block("block")
                f.array("positions").forEach { plan.set(f.toPos(it, "positions"), block) }
            }
            "fill" -> {
                val block = f.block("block")
                val keep = f.flag("keep", false)
                f.box().forEach { if (!keep || plan.get(it).isAir) plan.set(it, block) }
            }
            "clear" -> f.box().forEach { if (!plan.get(it).isAir) plan.set(it, BlockSpec.AIR) }
            "replace" -> replace(f, plan)
            "hollow_box" -> {
                val box = f.box()
                val block = f.block("block")
                val top = f.flag("top", true)
                val bottom = f.flag("bottom", true)
                val clear = f.flag("clear_inside", true)
                box.forEach { p ->
                    val side = p.x == box.min.x || p.x == box.max.x || p.z == box.min.z || p.z == box.max.z
                    when {
                        side || (top && p.y == box.max.y) || (bottom && p.y == box.min.y) -> plan.set(p, block)
                        clear && !plan.get(p).isAir -> plan.set(p, BlockSpec.AIR)
                    }
                }
            }
            "walls" -> {
                val box = f.box()
                val block = f.block("block")
                for (y in box.min.y..box.max.y) {
                    for (x in box.min.x..box.max.x) {
                        plan.set(Pos(x, y, box.min.z), block)
                        plan.set(Pos(x, y, box.max.z), block)
                    }
                    for (z in box.min.z + 1 until box.max.z) {
                        plan.set(Pos(box.min.x, y, z), block)
                        plan.set(Pos(box.max.x, y, z), block)
                    }
                }
            }
            "line" -> line(f.pos("from"), f.pos("to"), f.block("block"), plan)
            "cylinder" -> cylinder(f, plan)
            "ellipsoid" -> ellipsoid(f, plan)
            "scatter" -> scatter(f, plan)
            "gable_roof" -> gableRoof(f, plan)
            "door" -> door(f, plan)
            "transform" -> transform(f, plan)
            else -> f.fail("unknown op '$kind'. Available: set, blocks, fill, clear, replace, hollow_box, walls, line, cylinder, ellipsoid, scatter, gable_roof, door, transform")
        }
    }

    private fun replace(f: Fields, plan: BlockPlan) {
        val match = f.block("match")
        val with = f.block("with")
        f.box().forEach { p ->
            val current = plan.get(p)
            if (current.id == match.id && match.properties.all { current.properties[it.key] == it.value }) {
                plan.set(p, if (with.properties.isEmpty() && !with.isAir) BlockSpec(with.id, current.properties) else with)
            }
        }
    }

    private fun line(from: Pos, to: Pos, block: BlockSpec, plan: BlockPlan) {
        val steps = maxOf(abs(to.x - from.x), abs(to.y - from.y), abs(to.z - from.z))
        for (i in 0..steps) {
            val t = if (steps == 0) 0.0 else i / steps.toDouble()
            plan.set(Pos(lerp(from.x, to.x, t), lerp(from.y, to.y, t), lerp(from.z, to.z, t)), block)
        }
    }

    private fun lerp(a: Int, b: Int, t: Double) = (a + (b - a) * t).roundToInt()

    private fun cylinder(f: Fields, plan: BlockPlan) {
        val center = f.pos("center")
        val radius = f.number("radius", 0.0..512.0)
        val height = f.number("height", 1.0..512.0).toInt()
        val block = f.block("block")
        val hollow = f.flag("hollow", false)
        val outer = (radius + 0.5) * (radius + 0.5)
        val inner = (radius - 0.5) * (radius - 0.5)
        val reach = ceil(radius).toInt()
        for (dy in 0 until height) for (dx in -reach..reach) for (dz in -reach..reach) {
            val distance = dx * dx + dz * dz
            if (distance > outer || (hollow && distance < inner)) continue
            plan.set(center + Pos(dx, dy, dz), block)
        }
    }

    private fun ellipsoid(f: Fields, plan: BlockPlan) {
        val center = f.pos("center")
        val rx = f.number("rx", 0.5..256.0)
        val ry = f.number("ry", 0.5..256.0)
        val rz = f.number("rz", 0.5..256.0)
        if ((2 * rx + 1) * (2 * ry + 1) * (2 * rz + 1) > MAX_REGION) f.fail("the ellipsoid is too large for one operation")
        val block = f.block("block")
        val hollow = f.flag("hollow", false)
        val keep = f.flag("keep", false)
        fun sq(v: Double) = v * v
        for (dy in -ceil(ry).toInt()..ceil(ry).toInt()) for (dz in -ceil(rz).toInt()..ceil(rz).toInt()) for (dx in -ceil(rx).toInt()..ceil(rx).toInt()) {
            if (sq(dx / (rx + 0.35)) + sq(dy / (ry + 0.35)) + sq(dz / (rz + 0.35)) > 1) continue
            if (hollow && sq(dx / maxOf(0.1, rx - 0.8)) + sq(dy / maxOf(0.1, ry - 0.8)) + sq(dz / maxOf(0.1, rz - 0.8)) < 1) continue
            val p = center + Pos(dx, dy, dz)
            if (keep && !plan.get(p).isAir) continue
            plan.set(p, block)
        }
    }

    private fun scatter(f: Fields, plan: BlockPlan) {
        val choices = f.array("blocks").map { element ->
            val entry = element as? JsonObject ?: f.fail("'blocks' must be a list of {block, weight}")
            val inner = Fields(entry, f.index)
            inner.block("block") to (if (entry.has("weight")) inner.number("weight", 0.001..1000.0) else 1.0)
        }
        if (choices.isEmpty()) f.fail("'blocks' cannot be empty")
        val total = choices.sumOf { it.second }
        val only = if (f.has("only")) f.array("only").map { BlockSpec.parse(it.asString).id }.toSet() else null
        val density = if (f.has("density")) f.number("density", 0.0..1.0) else 0.2
        val surfaceOnly = f.flag("surface_only", false)
        val above = f.flag("place_above", false)
        val random = Random(if (f.has("seed")) f.number("seed", -1e15..1e15).toLong() else 1L)
        // Decided before anything is placed, so blocks scattered here do not become surfaces themselves.
        val picked = ArrayList<Pair<Pos, BlockSpec>>()
        f.box().forEach { p ->
            val current = plan.get(p)
            if (current.isAir || (only != null && current.id !in only)) return@forEach
            val up = p + Pos(0, 1, 0)
            if ((surfaceOnly || above) && !plan.get(up).isAir) return@forEach
            if (random.nextDouble() >= density) return@forEach
            var roll = random.nextDouble() * total
            val block = choices.firstOrNull { roll -= it.second; roll < 0 }?.first ?: choices.last().first
            picked += (if (above) up else p) to block
        }
        picked.forEach { (p, block) -> plan.set(p, block) }
    }

    private fun gableRoof(f: Fields, plan: BlockPlan) {
        val box = f.box()
        val y0 = f.pos("from").y
        val alongX = when (f.string("ridge")) {
            "x" -> true
            "z" -> false
            else -> f.fail("'ridge' must be \"x\" or \"z\"")
        }
        val material = f.string("material").removePrefix("minecraft:")
        val overhang = if (f.has("overhang")) f.number("overhang", 0.0..3.0).toInt() else 0
        val gable = if (f.has("gable_block")) f.block("gable_block") else null
        fun stair(facing: String) = BlockSpec("minecraft:${material}_stairs", mapOf("facing" to facing, "half" to "bottom"))
        val (lowFacing, highFacing) = if (alongX) "south" to "north" else "east" to "west"
        val start = (if (alongX) box.min.x else box.min.z)
        val end = (if (alongX) box.max.x else box.max.z)
        var low = (if (alongX) box.min.z else box.min.x) - overhang
        var high = (if (alongX) box.max.z else box.max.x) + overhang
        fun at(across: Int, along: Int, y: Int) = if (alongX) Pos(along, y, across) else Pos(across, y, along)
        var y = y0
        while (low <= high) {
            for (along in start - overhang..end + overhang) {
                if (low == high) {
                    plan.set(at(low, along, y), BlockSpec("minecraft:${material}_slab", mapOf("type" to "bottom")))
                } else {
                    plan.set(at(low, along, y), stair(lowFacing))
                    plan.set(at(high, along, y), stair(highFacing))
                }
            }
            if (gable != null) {
                for (across in low + 1 until high) {
                    plan.set(at(across, start, y), gable)
                    plan.set(at(across, end, y), gable)
                }
            }
            low++
            high--
            y++
        }
    }

    private fun door(f: Fields, plan: BlockPlan) {
        val pos = f.pos("pos")
        val facing = f.string("facing")
        if (facing !in setOf("north", "east", "south", "west")) f.fail("'facing' must be north, east, south or west")
        val material = (f.optionalString("material") ?: "oak").removePrefix("minecraft:").removeSuffix("_door")
        val properties = mapOf("facing" to facing, "hinge" to (f.optionalString("hinge") ?: "left"))
        plan.set(pos, BlockSpec("minecraft:${material}_door", properties + ("half" to "lower")))
        plan.set(pos + Pos(0, 1, 0), BlockSpec("minecraft:${material}_door", properties + ("half" to "upper")))
    }

    private fun transform(f: Fields, plan: BlockPlan) {
        val box = f.box()
        val how = f.string("how")
        val offset = if (f.has("offset")) f.pos("offset") else Pos(0, 0, 0)
        val width = box.max.x - box.min.x
        val length = box.max.z - box.min.z
        val place: (Int, Int, BlockSpec) -> Triple<Int, Int, BlockSpec> = when (how) {
            "translate" -> { x, z, b -> Triple(x, z, b) }
            "mirror_x" -> { x, z, b -> Triple(width - x, z, b.mirrored('x')) }
            "mirror_z" -> { x, z, b -> Triple(x, length - z, b.mirrored('z')) }
            "rotate_90" -> { x, z, b -> Triple(length - z, x, b.rotated(1)) }
            "rotate_180" -> { x, z, b -> Triple(width - x, length - z, b.rotated(2)) }
            "rotate_270" -> { x, z, b -> Triple(z, width - x, b.rotated(3)) }
            else -> f.fail("'how' must be translate, mirror_x, mirror_z, rotate_90, rotate_180 or rotate_270")
        }
        val cells = ArrayList<Pair<Pos, BlockSpec>>()
        box.forEach { p -> plan.get(p).let { if (!it.isAir) cells += p to it } }
        if (f.flag("move", false)) cells.forEach { plan.set(it.first, BlockSpec.AIR) }
        for ((p, block) in cells) {
            val (x, z, turned) = place(p.x - box.min.x, p.z - box.min.z, block)
            plan.set(Pos(box.min.x + x, p.y, box.min.z + z) + offset, turned)
        }
    }

    private val COMPONENT_NAME = Regex("[a-z0-9_]{1,60}")

    private class Fields(val json: JsonObject, val index: Int) {
        fun fail(message: String): Nothing = throw ToolException("operations[$index]: $message.")

        fun has(key: String) = json.has(key) && !json[key].isJsonNull

        fun optionalString(key: String): String? {
            val value = json[key]?.takeIf { !it.isJsonNull } ?: return null
            if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) fail("'$key' must be a string")
            return value.asString
        }

        fun string(key: String) = optionalString(key) ?: fail("'$key' is required")

        fun block(key: String): BlockSpec = try {
            BlockSpec.parse(string(key))
        } catch (e: ToolException) {
            fail(e.message.orEmpty().trimEnd('.'))
        }

        fun flag(key: String, default: Boolean): Boolean {
            val value = json[key]?.takeIf { !it.isJsonNull } ?: return default
            if (!value.isJsonPrimitive || !value.asJsonPrimitive.isBoolean) fail("'$key' must be true or false")
            return value.asBoolean
        }

        fun number(key: String, range: ClosedFloatingPointRange<Double>): Double {
            val value = json[key]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            if (value == null || value !in range) fail("'$key' must be a number from ${range.start} to ${range.endInclusive}")
            return value
        }

        fun array(key: String): JsonArray = json[key] as? JsonArray ?: fail("'$key' must be a list")

        fun pos(key: String): Pos = toPos(json[key] ?: fail("'$key' is required"), key)

        fun toPos(value: JsonElement, key: String): Pos {
            val parts = (value as? JsonArray)?.takeIf { it.size() == 3 }?.map { part ->
                part.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
                    ?.takeIf { it % 1.0 == 0.0 && abs(it) <= 30_000_000 }?.toInt()
            }
            if (parts == null || parts.any { it == null }) fail("'$key' must be [x, y, z] with whole numbers")
            return Pos(parts[0]!!, parts[1]!!, parts[2]!!)
        }

        fun box(): Box {
            val box = Box.of(pos("from"), pos("to"))
            if (box.volume > MAX_REGION) fail("the region has ${box.volume} blocks, the most one operation can cover is $MAX_REGION")
            return box
        }
    }

    private const val MAX_REGION = 8_000_000L
}
