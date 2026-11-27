package io.github.dnlblasco.mcmcp.builder

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class InspectionTest {
    private val blocks = HashMap<Pos, BlockSpec>()
    private val source = BlockSource { blocks[it] ?: BlockSpec.AIR }
    private val box = Box(Pos(0, 0, 0), Pos(9, 9, 9))

    private fun set(x: Int, y: Int, z: Int, block: String) {
        blocks[Pos(x, y, z)] = BlockSpec.parse(block)
    }

    @TempDir
    lateinit var directory: Path

    @Test
    fun `query counts blocks and maps heights`() {
        set(0, 0, 0, "stone")
        set(0, 3, 0, "dirt")
        val result = Inspection.query(source, Box(Pos(0, 0, 0), Pos(1, 5, 0)), heights = true)
        assertEquals(2, result["blocks"].asInt)
        assertEquals("[[3,null]]", result["heights"].toString())
    }

    @Test
    fun `a column from the ground is fine and a loose block floats`() {
        for (y in 0..4) set(2, y, 2, "stone")
        set(7, 6, 7, "gold_block")
        val result = Inspection.check(source, box)
        assertEquals(1, result["floating_blocks"].asInt)
        assertTrue("gold_block at 7,6,7" in result["issues"].toString())
    }

    @Test
    fun `blocks resting on something outside the region do not float`() {
        set(5, 3, 5, "stone")
        set(5, 2, 5, "dirt")
        assertEquals(0, Inspection.check(source, Box(Pos(0, 3, 0), Pos(9, 9, 9)).let { Box(it.min + Pos(0, 0, 0), it.max) })["floating_blocks"].asInt)
    }

    @Test
    fun `doors need both halves and room to walk through`() {
        set(4, 0, 4, "oak_door[facing=north,half=lower]")
        assertTrue("missing its upper half" in Inspection.check(source, box)["issues"].toString())
        set(4, 1, 4, "oak_door[facing=north,half=upper]")
        set(4, 0, 5, "stone")
        assertTrue("blocked by minecraft:stone at 4,0,5" in Inspection.check(source, box)["issues"].toString())
    }

    @Test
    fun `schematics round trip`() {
        set(1, 2, 3, "oak_stairs[facing=west,half=top]")
        set(4, 4, 4, "stone")
        val schematics = Schematics(directory) { 1 }
        assertEquals(2, schematics.export("sample", source, Box(Pos(1, 2, 3), Pos(4, 4, 4))))
        assertEquals(listOf("sample"), schematics.names())
        assertEquals(
            mapOf(Pos(100, 50, 100) to blocks.getValue(Pos(1, 2, 3)), Pos(103, 52, 101) to blocks.getValue(Pos(4, 4, 4))),
            schematics.read("sample", Pos(100, 50, 100), includeAir = false),
        )
        assertEquals(24, schematics.read("sample", Pos(0, 0, 0), includeAir = true).size)
    }

    @Test
    fun `schematic names cannot leave the folder`() {
        val schematics = Schematics(directory) { 1 }
        for (name in listOf("../escape", "a/b", "C:thing", "nul")) {
            assertThrows(ToolException::class.java, { schematics.export(name, source, box) }, name)
        }
    }
}
