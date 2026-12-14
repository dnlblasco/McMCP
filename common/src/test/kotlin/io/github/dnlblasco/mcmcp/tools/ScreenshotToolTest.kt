package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ScreenshotToolTest {
    private val tool = ScreenshotTool { Frame(400, 200, IntArray(400 * 200) { 0xFF3366 }) }
    private fun call(arguments: String) = tool.call(JsonParser.parseString(arguments).asJsonObject)

    @Test
    fun `downscales keeping the aspect ratio`() {
        val image = ImageIO.read(ByteArrayInputStream(call("""{"max_width":100}""").images.single().bytes))
        assertEquals(100 to 50, image.width to image.height)
    }

    @Test
    fun `never upscales`() {
        assertEquals("400x200 jpeg", call("{}").text)
    }

    @Test
    fun `png keeps exact colors`() {
        val result = call("""{"format":"png"}""")
        assertEquals("image/png", result.images.single().mimeType)
        assertEquals(0xFF3366, ImageIO.read(ByteArrayInputStream(result.images.single().bytes)).getRGB(5, 5) and 0xFFFFFF)
    }

    @Test
    fun `rejects unknown formats`() {
        assertThrows(ToolException::class.java) { call("""{"format":"bmp"}""") }
    }
}
