package io.github.dnlblasco.mcmcp.builder

/** Groups blocks of the same kind into as few boxes as a greedy pass finds, so that each box can be one `/fill`. */
fun <K : Any> cuboids(blocks: Map<Pos, K>, maxVolume: Int = 32_768): List<Pair<Box, K>> {
    val remaining = HashMap(blocks)
    val result = ArrayList<Pair<Box, K>>()
    for (start in blocks.keys.sortedWith(compareBy<Pos>({ it.y }, { it.z }, { it.x }))) {
        val kind = remaining[start] ?: continue
        fun matches(x: Int, y: Int, z: Int) = remaining[Pos(x, y, z)] == kind

        var maxX = start.x
        while (maxX - start.x + 2 <= maxVolume && matches(maxX + 1, start.y, start.z)) maxX++
        val width = maxX - start.x + 1
        var maxZ = start.z
        while (width.toLong() * (maxZ - start.z + 2) <= maxVolume && (start.x..maxX).all { matches(it, start.y, maxZ + 1) }) maxZ++
        val area = width.toLong() * (maxZ - start.z + 1)
        var maxY = start.y
        while (area * (maxY - start.y + 2) <= maxVolume &&
            (start.z..maxZ).all { z -> (start.x..maxX).all { x -> matches(x, maxY + 1, z) } }
        ) {
            maxY++
        }

        val box = Box(start, Pos(maxX, maxY, maxZ))
        box.forEach { remaining.remove(it) }
        result += box to kind
    }
    return result
}
