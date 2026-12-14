package io.github.dnlblasco.mcmcp.builder

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.ToolException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OperationsTest {
    private fun apply(json: String, world: Map<Pos, BlockSpec> = emptyMap()): Map<Pos, BlockSpec> {
        val plan = BlockPlan({ world[it] ?: BlockSpec.AIR })
        Operations.apply(JsonParser.parseString(json).asJsonArray, plan)
        return plan.changes()
    }

    private fun spec(text: String) = BlockSpec.parse(text)

    @Test
    fun `fill covers both corners in any order`() {
        val result = apply("""[{"op":"fill","from":[2,1,2],"to":[0,0,0],"block":"stone"}]""")
        assertEquals(18, result.size)
        assertTrue(result.values.all { it == spec("minecraft:stone") })
    }

    @Test
    fun `fill with keep leaves existing blocks alone`() {
        val result = apply("""[{"op":"fill","from":[0,0,0],"to":[2,0,0],"block":"stone","keep":true}]""", mapOf(Pos(1, 0, 0) to spec("dirt")))
        assertEquals(setOf(Pos(0, 0, 0), Pos(2, 0, 0)), result.keys)
    }

    @Test
    fun `later operations see earlier ones`() {
        val result = apply(
            """[{"op":"fill","from":[0,0,0],"to":[2,0,0],"block":"stone"},
                {"op":"replace","from":[0,0,0],"to":[1,0,0],"match":"stone","with":"andesite"}]""",
        )
        assertEquals(listOf("andesite", "andesite", "stone"), (0..2).map { result.getValue(Pos(it, 0, 0)).id.removePrefix("minecraft:") })
    }

    @Test
    fun `replace keeps the states of stairs`() {
        val result = apply(
            """[{"op":"replace","from":[0,0,0],"to":[0,0,0],"match":"oak_stairs","with":"spruce_stairs"}]""",
            mapOf(Pos(0, 0, 0) to spec("oak_stairs[facing=west,half=top]")),
        )
        assertEquals(spec("spruce_stairs[facing=west,half=top]"), result[Pos(0, 0, 0)])
    }

    @Test
    fun `walls leave the inside and hollow boxes clear it`() {
        val inside = mapOf(Pos(1, 1, 1) to spec("dirt"))
        assertTrue(Pos(1, 1, 1) !in apply("""[{"op":"walls","from":[0,0,0],"to":[2,2,2],"block":"stone"}]""", inside))
        assertEquals(BlockSpec.AIR, apply("""[{"op":"hollow_box","from":[0,0,0],"to":[2,2,2],"block":"stone"}]""", inside)[Pos(1, 1, 1)])
        assertEquals(24, apply("""[{"op":"walls","from":[0,0,0],"to":[2,2,2],"block":"stone"}]""").size)
    }

    @Test
    fun `round shapes are symmetric and hollow ones are empty`() {
        val sphere = apply("""[{"op":"ellipsoid","center":[0,0,0],"rx":6,"ry":6,"rz":6,"block":"stone","hollow":true}]""")
        assertTrue(Pos(0, 0, 0) !in sphere)
        assertTrue(Pos(6, 0, 0) in sphere && Pos(-6, 0, 0) in sphere && Pos(0, 6, 0) in sphere)
        val tower = apply("""[{"op":"cylinder","center":[0,10,0],"radius":4,"height":3,"block":"stone","hollow":true}]""")
        assertTrue(Pos(0, 10, 0) !in tower && Pos(4, 12, 0) in tower && Pos(4, 13, 0) !in tower)
    }

    @Test
    fun `scatter is repeatable and respects only`() {
        val world = (0 until 400).associate { Pos(it, 0, 0) to spec(if (it % 2 == 0) "stone" else "dirt") }
        val json = """[{"op":"scatter","from":[0,0,0],"to":[399,0,0],"blocks":[{"block":"mossy_cobblestone"}],"density":0.5,"only":["stone"],"seed":7}]"""
        val first = apply(json, world)
        assertEquals(first, apply(json, world))
        assertTrue(first.size in 60..140)
        assertTrue(first.keys.all { it.x % 2 == 0 })
    }

    @Test
    fun `scatter above places on top of surfaces`() {
        val result = apply(
            """[{"op":"scatter","from":[0,0,0],"to":[1,1,0],"blocks":[{"block":"poppy"}],"density":1,"place_above":true}]""",
            mapOf(Pos(0, 0, 0) to spec("grass_block"), Pos(1, 0, 0) to spec("grass_block"), Pos(1, 1, 0) to spec("stone")),
        )
        assertEquals(spec("poppy"), result[Pos(0, 1, 0)])
        assertEquals(spec("poppy"), result[Pos(1, 2, 0)])
    }

    @Test
    fun `a gable roof climbs towards its ridge`() {
        val result = apply("""[{"op":"gable_roof","from":[0,10,0],"to":[6,10,4],"ridge":"x","material":"spruce"}]""")
        assertEquals(spec("spruce_stairs[facing=south,half=bottom]"), result[Pos(3, 10, 0)])
        assertEquals(spec("spruce_stairs[facing=north,half=bottom]"), result[Pos(3, 10, 4)])
        assertEquals(spec("spruce_slab[type=bottom]"), result[Pos(3, 12, 2)])
    }

    @Test
    fun `a door has both halves`() {
        val result = apply("""[{"op":"door","pos":[1,2,3],"facing":"north","material":"spruce"}]""")
        assertEquals("lower", result.getValue(Pos(1, 2, 3)).properties["half"])
        assertEquals("upper", result.getValue(Pos(1, 3, 3)).properties["half"])
    }

    @Test
    fun `rotating turns positions and states together`() {
        val world = mapOf(Pos(0, 0, 0) to spec("oak_stairs[facing=north]"), Pos(2, 0, 0) to spec("oak_log[axis=x]"))
        val result = apply("""[{"op":"transform","from":[0,0,0],"to":[2,0,0],"how":"rotate_90","offset":[10,0,0]}]""", world)
        assertEquals(spec("oak_stairs[facing=east]"), result[Pos(10, 0, 0)])
        assertEquals(spec("oak_log[axis=z]"), result[Pos(10, 0, 2)])
    }

    @Test
    fun `mirroring flips facing, hinges and corner stairs`() {
        assertEquals(spec("oak_door[facing=west,hinge=right]"), spec("oak_door[facing=east,hinge=left]").mirrored('x'))
        assertEquals(spec("oak_stairs[facing=south,shape=inner_right]"), spec("oak_stairs[facing=north,shape=inner_left]").mirrored('z'))
        assertEquals(spec("oak_fence[west=true,north=false]"), spec("oak_fence[east=true,north=false]").mirrored('x'))
    }

    @Test
    fun `rails keep valid shapes when turned`() {
        assertEquals("east_west", spec("rail[shape=north_south]").rotated(1).properties["shape"])
        assertEquals("south_west", spec("rail[shape=south_east]").rotated(1).properties["shape"])
        assertEquals("ascending_east", spec("rail[shape=ascending_north]").rotated(1).properties["shape"])
    }

    @Test
    fun `moving a region clears where it was`() {
        val result = apply("""[{"op":"transform","from":[0,0,0],"to":[0,0,0],"how":"translate","offset":[0,5,0],"move":true}]""", mapOf(Pos(0, 0, 0) to spec("stone")))
        assertEquals(BlockSpec.AIR, result[Pos(0, 0, 0)])
        assertEquals(spec("stone"), result[Pos(0, 5, 0)])
    }

    @Test
    fun `components name the blocks of their operation`() {
        val plan = BlockPlan({ BlockSpec.AIR })
        Operations.apply(
            JsonParser.parseString("""[{"op":"set","pos":[0,0,0],"block":"stone","component":"keep"},{"op":"set","pos":[1,0,0],"block":"stone"}]""").asJsonArray,
            plan,
        )
        assertEquals(mapOf(Pos(0, 0, 0) to "keep"), plan.components())
    }

    @Test
    fun `errors name the operation that is wrong`() {
        val error = assertThrows(ToolException::class.java) {
            apply("""[{"op":"set","pos":[0,0,0],"block":"stone"},{"op":"fill","from":[0,0],"to":[1,1,1],"block":"stone"}]""")
        }
        assertTrue(error.message!!.startsWith("operations[1]"), error.message)
    }

    @Test
    fun `huge regions are refused before doing any work`() {
        assertThrows(ToolException::class.java) { apply("""[{"op":"fill","from":[0,0,0],"to":[100000,300,100000],"block":"stone"}]""") }
    }
}
