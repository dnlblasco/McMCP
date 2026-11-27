package io.github.dnlblasco.mcmcp.builder

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException

/** Reading back what is in a region, for planning a build or checking one. */
object Inspection {
    private const val MAX_VOLUME = 4_000_000L
    private const val MAX_LISTED = 400
    private const val MAX_COLUMNS = 4_096L

    private fun requireSize(box: Box) {
        if (box.volume > MAX_VOLUME) throw ToolException("The region has ${box.volume} blocks, the most that can be read at once is $MAX_VOLUME. Look at a smaller part.")
    }

    fun query(source: BlockSource, box: Box, heights: Boolean): JsonObject {
        requireSize(box)
        val columns = (box.max.x - box.min.x + 1L) * (box.max.z - box.min.z + 1L)
        if (heights && columns > MAX_COLUMNS) throw ToolException("A height map covers at most $MAX_COLUMNS columns, such as 64x64. Use a smaller region.")
        val counts = HashMap<BlockSpec, Int>()
        val listed = JsonArray()
        var total = 0
        box.forEach { pos ->
            val block = source.get(pos)
            if (block.isAir) return@forEach
            counts.merge(block, 1, Int::plus)
            if (++total <= MAX_LISTED) listed.add("$pos $block")
        }
        return JsonObject().apply {
            addProperty("blocks", total)
            add("most_common", JsonObject().apply {
                counts.entries.sortedByDescending { it.value }.take(30).forEach { addProperty(it.key.toString(), it.value) }
            })
            if (total in 1..MAX_LISTED) add("positions", listed)
            if (heights) {
                addProperty("heights_layout", "One row per z from north to south, one number per x from west to east: y of the highest block in the region, or null.")
                add("heights", JsonArray().apply {
                    for (z in box.min.z..box.max.z) add(JsonArray().apply {
                        for (x in box.min.x..box.max.x) {
                            val top = (box.max.y downTo box.min.y).firstOrNull { !source.get(Pos(x, it, z)).isAir }
                            if (top == null) add(com.google.gson.JsonNull.INSTANCE) else add(top)
                        }
                    })
                })
            }
        }
    }

    fun check(source: BlockSource, box: Box): JsonObject {
        requireSize(box)
        val issues = JsonArray()
        val unvisited = HashSet<Pos>()
        box.forEach { if (!source.get(it).isAir) unvisited += it }
        val total = unvisited.size

        fun checkDoor(pos: Pos, door: BlockSpec) {
            val half = door.properties["half"] ?: return
            val other = source.get(pos + Pos(0, if (half == "lower") 1 else -1, 0))
            if (other.id != door.id || other.properties["half"] == half) {
                issues.add("Door at $pos is missing its ${if (half == "lower") "upper" else "lower"} half.")
                return
            }
            if (half != "lower") return
            val step = when (door.properties["facing"]) {
                "north", "south" -> Pos(0, 0, 1)
                "east", "west" -> Pos(1, 0, 0)
                else -> return
            }
            for (side in listOf(step, Pos(-step.x, 0, -step.z))) {
                val blocking = listOf(pos + side, pos + side + Pos(0, 1, 0)).firstOrNull { !passable(source.get(it)) }
                if (blocking != null) issues.add("Door at $pos is blocked by ${source.get(blocking).id} at $blocking.")
            }
        }
        unvisited.forEach { pos ->
            val block = source.get(pos)
            if (block.id.endsWith("_door")) checkDoor(pos, block)
        }

        // A group of touching blocks is held up if it reaches the bottom of the region or touches anything outside it.
        var floating = 0
        val queue = ArrayDeque<Pos>()
        while (unvisited.isNotEmpty()) {
            val start = unvisited.first()
            unvisited.remove(start)
            queue += start
            var size = 0
            var supported = false
            var lowest = start
            while (queue.isNotEmpty()) {
                val pos = queue.removeLast()
                size++
                if (pos.y < lowest.y) lowest = pos
                if (pos.y == box.min.y) supported = true
                for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                    val next = Pos(pos.x + dx, pos.y + dy, pos.z + dz)
                    if (unvisited.remove(next)) queue += next
                    else if (!supported && next !in box && !source.get(next).isAir) supported = true
                }
            }
            if (!supported) {
                floating += size
                if (issues.size() < 40) issues.add("$size block(s) are floating, not connected to the ground. The lowest is ${source.get(lowest).id} at $lowest.")
            }
        }

        return JsonObject().apply {
            addProperty("blocks", total)
            addProperty("floating_blocks", floating)
            add("issues", issues)
        }
    }

    private val PASSABLE = Regex("air$|torch|button|sign|carpet|pressure_plate|_door|rail|flower|short_grass|tall_grass|fern|vine|lantern|ladder|banner|cobweb|:snow$|water")

    private fun passable(block: BlockSpec) = PASSABLE.containsMatchIn(block.id)
}
