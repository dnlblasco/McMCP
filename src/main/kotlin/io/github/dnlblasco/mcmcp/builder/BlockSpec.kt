package io.github.dnlblasco.mcmcp.builder

import io.github.dnlblasco.mcmcp.protocol.ToolException

/** A block id with the states that were given for it, such as `minecraft:oak_stairs[facing=north]`. */
data class BlockSpec(val id: String, val properties: Map<String, String> = emptyMap()) {
    val isAir get() = id == AIR.id

    override fun toString() =
        if (properties.isEmpty()) id else properties.entries.sortedBy { it.key }.joinToString(",", "$id[", "]") { "${it.key}=${it.value}" }

    /** Rotated clockwise, seen from above, by [quarters] quarter turns. */
    fun rotated(quarters: Int): BlockSpec {
        val turns = Math.floorMod(quarters, 4)
        if (turns == 0 || properties.isEmpty()) return this
        fun turn(direction: String) = COMPASS.indexOf(direction).let { if (it < 0) direction else COMPASS[(it + turns) % 4] }
        val result = LinkedHashMap<String, String>()
        for ((key, value) in properties) {
            when {
                // Fences, panes, walls and vines have one property per side.
                key in COMPASS -> result[turn(key)] = value
                key == "facing" -> result[key] = turn(value)
                key == "axis" && turns % 2 == 1 && value != "y" -> result[key] = if (value == "x") "z" else "x"
                key == "rotation" -> result[key] = value.toIntOrNull()?.let { ((it + 4 * turns) % 16).toString() } ?: value
                key == "shape" -> result[key] = RAIL_PART.replace(value) { turn(it.value) }.let(::normalizeRail)
                else -> result[key] = value
            }
        }
        return BlockSpec(id, result)
    }

    /** Mirrored so that the [axis] coordinate (`x` or `z`) is negated. */
    fun mirrored(axis: Char): BlockSpec {
        if (properties.isEmpty()) return this
        val (a, b) = if (axis == 'x') "east" to "west" else "north" to "south"
        fun flip(direction: String) = when (direction) {
            a -> b
            b -> a
            else -> direction
        }
        val result = LinkedHashMap<String, String>()
        for ((key, value) in properties) {
            when {
                key in COMPASS -> result[flip(key)] = value
                key == "facing" -> result[key] = flip(value)
                key == "rotation" -> result[key] = value.toIntOrNull()?.let { Math.floorMod((if (axis == 'x') 16 else 8) - it, 16).toString() } ?: value
                key == "hinge" || (key == "type" && value in setOf("left", "right")) -> result[key] = swapSides(value)
                key == "shape" && ("inner" in value || "outer" in value) -> result[key] = swapSides(value)
                key == "shape" -> result[key] = RAIL_PART.replace(value) { flip(it.value) }.let(::normalizeRail)
                else -> result[key] = value
            }
        }
        return BlockSpec(id, result)
    }

    companion object {
        val AIR = BlockSpec("minecraft:air")
        private val COMPASS = listOf("north", "east", "south", "west")
        private val RAIL_PART = Regex("north|east|south|west")
        private val ID = Regex("[a-z0-9_.-]+(:[a-z0-9_./-]+)?")

        private fun swapSides(value: String) =
            if ("left" in value) value.replace("left", "right") else value.replace("right", "left")

        /** Rails name their ends in a fixed order, such as north_south or south_east. */
        private fun normalizeRail(shape: String): String {
            val ends = shape.split('_')
            if (ends.size != 2 || !ends.all { it in COMPASS }) return shape
            val set = ends.toSet()
            return when (set) {
                setOf("north", "south") -> "north_south"
                setOf("east", "west") -> "east_west"
                else -> (if ("north" in set) "north" else "south") + "_" + (if ("east" in set) "east" else "west")
            }
        }

        fun parse(text: String): BlockSpec {
            val trimmed = text.trim()
            val bracket = trimmed.indexOf('[')
            val name = if (bracket < 0) trimmed else trimmed.substring(0, bracket)
            if (!ID.matches(name)) throw ToolException("'$text' is not a block. Write it like oak_planks or oak_stairs[facing=north,half=top].")
            val id = if (':' in name) name else "minecraft:$name"
            if (bracket < 0) return BlockSpec(id)
            if (!trimmed.endsWith("]")) throw ToolException("'$text' is missing its closing ']'.")
            val properties = LinkedHashMap<String, String>()
            trimmed.substring(bracket + 1, trimmed.length - 1).split(',').filter { it.isNotBlank() }.forEach { pair ->
                val parts = pair.split('=').map { it.trim() }
                if (parts.size != 2 || parts.any { it.isEmpty() }) throw ToolException("'$pair' in '$text' is not a block state. Write states as name=value.")
                properties[parts[0]] = parts[1]
            }
            return BlockSpec(id, properties)
        }
    }
}
