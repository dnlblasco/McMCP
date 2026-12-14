package io.github.dnlblasco.mcmcp.builder

import io.github.dnlblasco.mcmcp.protocol.ToolException

data class Pos(val x: Int, val y: Int, val z: Int) {
    operator fun plus(other: Pos) = Pos(x + other.x, y + other.y, z + other.z)
    override fun toString() = "$x,$y,$z"
}

data class Box(val min: Pos, val max: Pos) {
    val volume get() = (max.x - min.x + 1L) * (max.y - min.y + 1L) * (max.z - min.z + 1L)

    operator fun contains(p: Pos) = p.x in min.x..max.x && p.y in min.y..max.y && p.z in min.z..max.z

    inline fun forEach(action: (Pos) -> Unit) {
        for (y in min.y..max.y) for (z in min.z..max.z) for (x in min.x..max.x) action(Pos(x, y, z))
    }

    companion object {
        fun of(a: Pos, b: Pos) = Box(
            Pos(minOf(a.x, b.x), minOf(a.y, b.y), minOf(a.z, b.z)),
            Pos(maxOf(a.x, b.x), maxOf(a.y, b.y), maxOf(a.z, b.z)),
        )
    }
}

/** Read access to the blocks that are in the world before a build is applied. */
fun interface BlockSource {
    fun get(pos: Pos): BlockSpec
}

/**
 * The blocks a build is going to set, on top of what is already in the world. Operations read through it, so a later
 * operation sees what the earlier ones did.
 */
class BlockPlan(private val world: BlockSource, val maxBlocks: Int = MAX_BLOCKS) {
    private val changes = LinkedHashMap<Pos, BlockSpec>()
    private val components = HashMap<Pos, String>()

    /** Name given to the blocks set from now on, or null. */
    var component: String? = null

    val size get() = changes.size

    fun get(pos: Pos): BlockSpec = changes[pos] ?: world.get(pos)

    fun set(pos: Pos, block: BlockSpec) {
        if (changes.put(pos, block) == null && changes.size > maxBlocks) {
            throw ToolException("This build touches more than $maxBlocks blocks. Split it into several calls.")
        }
        val name = component
        if (name == null || block.isAir) components.remove(pos) else components[pos] = name
    }

    fun changes(): Map<Pos, BlockSpec> = changes

    fun components(): Map<Pos, String> = components

    companion object {
        const val MAX_BLOCKS = 2_000_000
    }
}
