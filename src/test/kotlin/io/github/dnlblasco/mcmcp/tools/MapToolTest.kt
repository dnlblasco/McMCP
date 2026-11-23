package io.github.dnlblasco.mcmcp.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapToolTest {
    private fun terrain(yaw: Double = 0.0) = Terrain2D(
        minX = 0, minZ = 0, size = 64,
        colors = Array(64 * 64) { if (it % 64 < 32) 0x0000FF else null },
        heights = IntArray(64 * 64) { 70 },
        playerX = 48.0, playerY = 70.0, playerZ = 48.0, yaw = yaw,
    )

    private fun isRed(rgb: Int) = rgb and 0xFFFFFF == 0xFF0000

    @Test
    fun `draws loaded columns and leaves the rest black`() {
        val image = render(terrain())
        assertEquals(0x0000FF, image.getRGB(105, 105) and 0xFFFFFF)
        assertEquals(0, image.getRGB(605, 105) and 0xFFFFFF)
    }

    @Test
    fun `the arrow points where the player faces`() {
        val center = 480
        assertTrue(isRed(render(terrain(0.0)).getRGB(center, center + 9)))
        assertTrue(isRed(render(terrain(180.0)).getRGB(center, center - 9)))
        assertTrue(isRed(render(terrain(90.0)).getRGB(center - 9, center)))
        assertTrue(isRed(render(terrain(-90.0)).getRGB(center + 9, center)))
    }
}
