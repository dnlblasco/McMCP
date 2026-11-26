package io.github.dnlblasco.mcmcp.builder

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CuboidsTest {
    @Test
    fun `a solid box is one cuboid`() {
        val blocks = HashMap<Pos, String>()
        Box(Pos(0, 0, 0), Pos(9, 4, 6)).forEach { blocks[it] = "stone" }
        assertEquals(listOf(Box(Pos(0, 0, 0), Pos(9, 4, 6)) to "stone"), cuboids(blocks))
    }

    @Test
    fun `cuboids cover every block exactly once with the right kind`() {
        val random = Random(4)
        val blocks = HashMap<Pos, String>()
        Box(Pos(-5, -5, -5), Pos(6, 6, 6)).forEach {
            if (random.nextDouble() < 0.8) blocks[it] = if (random.nextDouble() < 0.7) "stone" else "dirt"
        }
        val covered = HashMap<Pos, String>()
        for ((box, kind) in cuboids(blocks)) box.forEach { assertEquals(null, covered.put(it, kind)) }
        assertEquals(blocks, covered)
    }

    @Test
    fun `no cuboid is larger than the limit`() {
        val blocks = HashMap<Pos, String>()
        Box(Pos(0, 0, 0), Pos(39, 39, 39)).forEach { blocks[it] = "stone" }
        assertTrue(cuboids(blocks, maxVolume = 5000).all { it.first.volume <= 5000 })
    }
}
