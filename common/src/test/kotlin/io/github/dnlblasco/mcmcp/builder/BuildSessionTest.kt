package io.github.dnlblasco.mcmcp.builder

import com.google.gson.JsonParser
import io.github.dnlblasco.mcmcp.protocol.ToolException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BuildSessionTest {
    private class FakeWorld : BuildWorld {
        val blocks = HashMap<Pos, BlockSpec>()
        var name = "one"
        var refusal: String? = null

        override fun key() = name

        override fun requireEditable() {
            refusal?.let { throw ToolException(it) }
        }

        override fun source() = BlockSource { blocks[it] ?: BlockSpec.AIR }

        override fun apply(changes: Map<Pos, BlockSpec>, replaceBlockEntities: Boolean): Applied {
            val before = HashMap<Pos, BlockSpec>()
            for ((pos, block) in changes) {
                val old = blocks[pos] ?: BlockSpec.AIR
                if (old == block) continue
                before[pos] = old
                if (block.isAir) blocks.remove(pos) else blocks[pos] = block
            }
            return Applied(before, before.keys.associateWith { blocks[it] ?: BlockSpec.AIR })
        }
    }

    private val world = FakeWorld()
    private val session = BuildSession(world)
    private val stone = BlockSpec.parse("stone")
    private val dirt = BlockSpec.parse("dirt")

    private fun build(json: String, label: String = "test") =
        session.apply(JsonParser.parseString(json).asJsonArray, label, replaceBlockEntities = false)

    private fun set(x: Int, block: String = "stone", component: String? = null) =
        build("""[{"op":"set","pos":[$x,0,0],"block":"$block"${component?.let { ""","component":"$it"""" } ?: ""}}]""")

    @Test
    fun `undo and redo`() {
        world.blocks[Pos(0, 0, 0)] = dirt
        set(0)
        session.undo()
        assertEquals(dirt, world.blocks[Pos(0, 0, 0)])
        session.redo()
        assertEquals(stone, world.blocks[Pos(0, 0, 0)])
    }

    @Test
    fun `a new build drops what could be redone`() {
        set(0)
        session.undo()
        set(1)
        assertThrows(ToolException::class.java) { session.redo() }
    }

    @Test
    fun `revert goes back to a checkpoint`() {
        set(0)
        session.checkpoint("walls")
        set(1)
        set(2)
        assertEquals(2, session.revert("walls")["edits_undone"].asInt)
        assertEquals(setOf(Pos(0, 0, 0)), world.blocks.keys)
    }

    @Test
    fun `nothing happens without permission`() {
        world.refusal = "not in creative"
        assertThrows(ToolException::class.java) { set(0) }
        assertTrue(world.blocks.isEmpty())
        world.refusal = null
        set(0)
        world.refusal = "not in creative"
        assertThrows(ToolException::class.java) { session.undo() }
        assertEquals(stone, world.blocks[Pos(0, 0, 0)])
    }

    @Test
    fun `protected regions reject the whole build`() {
        session.protect("house", Box.of(Pos(5, 0, 0), Pos(6, 0, 0)))
        assertThrows(ToolException::class.java) {
            build("""[{"op":"fill","from":[0,0,0],"to":[5,0,0],"block":"stone"}]""")
        }
        assertTrue(world.blocks.isEmpty())
        session.unprotect("house")
        set(5)
    }

    @Test
    fun `history is per world`() {
        set(0)
        world.name = "two"
        assertThrows(ToolException::class.java) { session.undo() }
    }

    @Test
    fun `components can be moved and removed`() {
        set(0, component = "post")
        set(1)
        session.moveComponent("post", Pos(0, 5, 0))
        assertEquals(setOf(Pos(0, 5, 0), Pos(1, 0, 0)), world.blocks.keys)
        session.removeComponent("post")
        assertEquals(setOf(Pos(1, 0, 0)), world.blocks.keys)
    }

    @Test
    fun `old edits are forgotten when the history gets too big`() {
        val small = BuildSession(world, maxRememberedBlocks = 150)
        repeat(3) {
            small.apply(JsonParser.parseString("""[{"op":"fill","from":[0,$it,0],"to":[99,$it,0],"block":"stone"}]""").asJsonArray, "row $it", false)
        }
        assertEquals(1, small.history().getAsJsonArray("edits").size())
    }
}
