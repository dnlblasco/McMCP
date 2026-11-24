package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PanoramaToolTest {
    private val captures = mutableListOf<Triple<Double, Double, Int>>()
    private val tool = PanoramaTool { yaw, pitch, height ->
        captures += Triple(yaw, pitch, height)
        Frame(854, 480, IntArray(854 * 480))
    }

    private fun call(arguments: String = "{}") = tool.call(JsonParser.parseString(arguments).asJsonObject)

    @Test
    fun `captures evenly spaced views`() {
        call("""{"views":4,"pitch":0,"height":5}""")
        assertEquals(listOf(0.0, 90.0, 180.0, 270.0).map { Triple(it, 0.0, 5) }, captures)
    }

    @Test
    fun `lays the views out in a grid`() {
        val image = ImageIO.read(ByteArrayInputStream(call().images.single().bytes))
        assertEquals(427 * 3 to 240 * 2, image.width to image.height)
    }

    @Test
    fun `names compass directions`() {
        assertEquals(listOf("S", "W", "N", "E", "S"), listOf(0, 90, 180, 270, 350).map(::compass))
    }

    @Test
    fun `brightens dark frames only`() {
        val dark = Frame(10, 10, IntArray(100) { 0xFF202020.toInt() })
        assertTrue(brighten(dark).pixels[0] and 0xFF > 0x50)
        val bright = Frame(10, 10, IntArray(100) { 0xFFA0A0A0.toInt() })
        assertSame(bright, brighten(bright))
    }
}
