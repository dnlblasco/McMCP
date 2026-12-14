package io.github.dnlblasco.mcmcp.game.path

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PathSearchTest {
    /** Flat ground at y 63 with some cells overridden. */
    private fun terrain(overrides: Map<Cell, Material> = emptyMap()) = Terrain { x, y, z ->
        overrides[Cell(x, y, z)] ?: if (y < 64) Material.SOLID else Material.OPEN
    }

    private fun search(terrain: Terrain, goal: Goal, maxNodes: Int = 5000) =
        PathSearch(terrain, Cell(0, 64, 0), goal, maxNodes).also { while (!it.advance(50)) Unit }

    private fun wall(height: Int, z: IntRange) =
        z.flatMap { wz -> (0 until height).map { Cell(3, 64 + it, wz) to Material.SOLID } }.toMap()

    @Test
    fun `walks straight on flat ground`() {
        val result = search(terrain(), Goal(5, null, 0, 0))
        assertTrue(result.complete)
        assertEquals((1..5).map { Cell(it, 64, 0) }, result.path)
    }

    @Test
    fun `goes around a wall`() {
        val result = search(terrain(wall(3, -3..3)), Goal(6, null, 0, 0))
        assertTrue(result.complete)
        assertTrue(result.path.any { it.z !in -3..3 })
    }

    @Test
    fun `climbs a one block step`() {
        val result = search(terrain(wall(1, -40..40)), Goal(3, null, 0, 0))
        assertTrue(result.complete)
        assertEquals(Cell(3, 65, 0), result.path.last())
    }

    @Test
    fun `drops down a ledge but not a cliff`() {
        fun pit(depth: Int) = Terrain { x, y, _ -> if (y < if (x < 3) 64 else 64 - depth) Material.SOLID else Material.OPEN }
        assertTrue(search(pit(3), Goal(5, null, 0, 0)).complete)
        assertFalse(search(pit(4), Goal(5, null, 0, 0)).complete)
    }

    @Test
    fun `does not walk over lava`() {
        val lava = (-400..400).associate { Cell(3, 63, it) to Material.BLOCKED }
        val result = search(terrain(lava), Goal(6, null, 0, 0))
        assertFalse(result.complete)
        assertTrue(result.path.none { it.x >= 3 })
    }

    @Test
    fun `does not cut corners diagonally`() {
        val pillar = mapOf(Cell(1, 64, 0) to Material.SOLID, Cell(1, 65, 0) to Material.SOLID)
        val result = search(terrain(pillar), Goal(1, null, 1, 0))
        assertEquals(listOf(Cell(0, 64, 1), Cell(1, 64, 1)), result.path)
    }

    @Test
    fun `stops within range of the goal`() {
        val result = search(terrain(), Goal(10, null, 0, 3))
        assertEquals(Cell(7, 64, 0), result.path.last())
    }

    @Test
    fun `returns the closest reachable cell when the goal is enclosed`() {
        val box = (-1..1).flatMap { x ->
            (-1..1).flatMap { z -> (64..66).map { Cell(8 + x, it, z) to Material.SOLID } }
        }.toMap()
        val result = search(terrain(box), Goal(8, 64, 0, 0))
        assertFalse(result.complete)
        assertTrue(result.path.isNotEmpty())
    }
}
