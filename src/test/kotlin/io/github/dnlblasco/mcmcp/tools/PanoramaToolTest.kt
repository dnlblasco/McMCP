package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class PanoramaToolTest {
    private class FakeCamera(val failOnCapture: Boolean = false) : Camera {
        val turns = mutableListOf<Pair<Double, Double>>()
        override fun rotation() = 42.0 to -5.0
        override fun turn(yaw: Double, pitch: Double) {
            turns += yaw to pitch
        }

        override fun capture(): Frame {
            if (failOnCapture) throw ToolException("minimized")
            return Frame(854, 480, IntArray(854 * 480))
        }
    }

    private fun call(camera: Camera, arguments: String = "{}") =
        PanoramaTool(camera) {}.call(JsonParser.parseString(arguments).asJsonObject)

    @Test
    fun `turns evenly and restores the original angle`() {
        val camera = FakeCamera()
        call(camera, """{"views":4,"pitch":0}""")
        assertEquals(listOf(0.0 to 0.0, 90.0 to 0.0, 180.0 to 0.0, 270.0 to 0.0, 42.0 to -5.0), camera.turns)
    }

    @Test
    fun `restores the angle when a capture fails`() {
        val camera = FakeCamera(failOnCapture = true)
        assertThrows(ToolException::class.java) { call(camera) }
        assertEquals(42.0 to -5.0, camera.turns.last())
    }

    @Test
    fun `lays the views out in a grid`() {
        val image = ImageIO.read(ByteArrayInputStream(call(FakeCamera()).images.single().bytes))
        assertEquals(427 * 3 to 240 * 2, image.width to image.height)
    }

    @Test
    fun `names compass directions`() {
        assertEquals(listOf("S", "W", "N", "E", "S"), listOf(0, 90, 180, 270, 350).map(::compass))
    }
}
