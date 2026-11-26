package io.github.dnlblasco.mcmcp.builder

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException

/** What a [BuildWorld] did when asked to set some blocks. */
class Applied(
    /** What was there before, for every block that was changed. */
    val before: Map<Pos, BlockSpec>,
    /** What is there now, for the same blocks. */
    val after: Map<Pos, BlockSpec>,
    /** Blocks left alone because they hold data, such as chests with items. */
    val skippedBlockEntities: Int = 0,
    /** Blocks that were requested but did not end up as requested, for instance because a server refused them. */
    val failed: Int = 0,
    /** Why the work stopped before the end, or null if it finished. */
    val interrupted: String? = null,
)

/** The world that builds happen in. */
interface BuildWorld {
    /** Identifies the world or server and dimension, so that history is not mixed up between them. */
    fun key(): String

    /** Throws [ToolException] unless the player is in creative mode and allowed to edit blocks here. */
    fun requireEditable()

    fun source(): BlockSource

    fun apply(changes: Map<Pos, BlockSpec>, replaceBlockEntities: Boolean): Applied
}

/** Builds, with undo history, named components and protected regions, kept separately for every world. */
class BuildSession(private val world: BuildWorld, private val maxRememberedBlocks: Int = 6_000_000) {
    private class Edit(val label: String, val before: Map<Pos, BlockSpec>, val after: Map<Pos, BlockSpec>)

    private class State {
        val done = ArrayList<Edit>()
        val undone = ArrayList<Edit>()

        /** Checkpoint name to the number of edits that were done when it was made. */
        val checkpoints = LinkedHashMap<String, Int>()
        val components = HashMap<Pos, String>()
        val protected = LinkedHashMap<String, Box>()
    }

    private val states = HashMap<String, State>()

    private fun state() = states.getOrPut(world.key()) { State() }

    @Synchronized
    fun apply(operations: JsonArray, label: String, replaceBlockEntities: Boolean): JsonObject {
        world.requireEditable()
        val plan = BlockPlan(world.source())
        Operations.apply(operations, plan)
        return commit(plan.changes(), label, replaceBlockEntities, plan.components())
    }

    @Synchronized
    fun commit(changes: Map<Pos, BlockSpec>, label: String, replaceBlockEntities: Boolean, components: Map<Pos, String> = emptyMap()): JsonObject {
        world.requireEditable()
        val state = state()
        checkProtection(state, changes.keys)
        val applied = world.apply(changes, replaceBlockEntities)
        if (applied.before.isNotEmpty()) {
            state.done += Edit(label, applied.before, applied.after)
            state.undone.clear()
            trim(state)
        }
        for (pos in applied.after.keys) {
            val name = components[pos]
            if (name == null) state.components.remove(pos) else state.components[pos] = name
        }
        return report(applied)
    }

    private fun checkProtection(state: State, positions: Collection<Pos>) {
        if (state.protected.isEmpty()) return
        for (pos in positions) {
            val hit = state.protected.entries.firstOrNull { pos in it.value } ?: continue
            throw ToolException("This would change $pos, inside the protected region '${hit.key}'. Nothing was built. Build around it, or remove the protection only if the user asks for it.")
        }
    }

    private fun trim(state: State) {
        var total = state.done.sumOf { it.before.size.toLong() }
        while (state.done.size > 1 && total > maxRememberedBlocks) {
            total -= state.done.removeAt(0).before.size
            val entries = state.checkpoints.entries.iterator()
            while (entries.hasNext()) {
                val entry = entries.next()
                if (entry.value == 0) entries.remove() else entry.setValue(entry.value - 1)
            }
        }
    }

    @Synchronized
    fun history(): JsonObject {
        val state = state()
        return JsonObject().apply {
            add("edits", JsonArray().apply {
                state.done.forEach { edit -> add(JsonObject().apply {
                    addProperty("label", edit.label)
                    addProperty("blocks", edit.before.size)
                }) }
            })
            addProperty("can_redo", state.undone.size)
            add("checkpoints", JsonArray().apply { state.checkpoints.keys.forEach(::add) })
        }
    }

    @Synchronized
    fun undo(): JsonObject {
        world.requireEditable()
        val state = state()
        val edit = state.done.lastOrNull() ?: throw ToolException("There is nothing to undo in this world.")
        val applied = world.apply(edit.before, replaceBlockEntities = true)
        // An interrupted undo stays in the history, so that it can be run again to finish.
        if (applied.interrupted == null) {
            state.done.removeAt(state.done.lastIndex)
            state.undone += edit
        }
        return report(applied).apply { addProperty("undone", edit.label) }
    }

    @Synchronized
    fun redo(): JsonObject {
        world.requireEditable()
        val state = state()
        val edit = state.undone.lastOrNull() ?: throw ToolException("There is nothing to redo in this world.")
        val applied = world.apply(edit.after, replaceBlockEntities = true)
        if (applied.interrupted == null) {
            state.undone.removeAt(state.undone.lastIndex)
            state.done += edit
        }
        return report(applied).apply { addProperty("redone", edit.label) }
    }

    @Synchronized
    fun checkpoint(name: String): JsonObject {
        val state = state()
        state.checkpoints[name] = state.done.size
        return JsonObject().apply { addProperty("checkpoint", name) }
    }

    @Synchronized
    fun revert(name: String): JsonObject {
        val state = state()
        val target = state.checkpoints[name]
            ?: throw ToolException("There is no checkpoint called '$name'. Call build_history with action list to see them.")
        var edits = 0
        while (state.done.size > target) {
            val result = undo()
            if (result.has("interrupted")) return result
            edits++
        }
        return JsonObject().apply {
            addProperty("reverted_to", name)
            addProperty("edits_undone", edits)
        }
    }

    @Synchronized
    fun components(): JsonObject {
        val byName = state().components.entries.groupBy({ it.value }, { it.key })
        return JsonObject().apply {
            add("components", JsonArray().apply {
                byName.toSortedMap().forEach { (name, positions) ->
                    add(JsonObject().apply {
                        addProperty("name", name)
                        addProperty("blocks", positions.size)
                        add("from", array(Pos(positions.minOf { it.x }, positions.minOf { it.y }, positions.minOf { it.z })))
                        add("to", array(Pos(positions.maxOf { it.x }, positions.maxOf { it.y }, positions.maxOf { it.z })))
                    })
                }
            })
        }
    }

    @Synchronized
    fun removeComponent(name: String): JsonObject {
        val positions = positionsOf(name)
        return commit(positions.associateWith { BlockSpec.AIR }, "remove $name", replaceBlockEntities = false)
    }

    @Synchronized
    fun moveComponent(name: String, offset: Pos): JsonObject {
        val positions = positionsOf(name)
        val source = world.source()
        val changes = LinkedHashMap<Pos, BlockSpec>()
        positions.forEach { changes[it] = BlockSpec.AIR }
        val moved = HashMap<Pos, String>()
        positions.forEach {
            changes[it + offset] = source.get(it)
            moved[it + offset] = name
        }
        return commit(changes, "move $name", replaceBlockEntities = false, components = moved)
    }

    private fun positionsOf(name: String): List<Pos> {
        world.requireEditable()
        return state().components.filterValues { it == name }.keys.toList().ifEmpty {
            throw ToolException("There is no component called '$name' in this world. Call build_components with action list to see them.")
        }
    }

    @Synchronized
    fun protect(name: String, box: Box): JsonObject {
        state().protected[name] = box
        return protections()
    }

    @Synchronized
    fun unprotect(name: String): JsonObject {
        state().protected.remove(name) ?: throw ToolException("There is no protected region called '$name'.")
        return protections()
    }

    @Synchronized
    fun protections(): JsonObject = JsonObject().apply {
        add("protected", JsonArray().apply {
            state().protected.forEach { (name, box) ->
                add(JsonObject().apply {
                    addProperty("name", name)
                    add("from", array(box.min))
                    add("to", array(box.max))
                })
            }
        })
    }

    private fun report(applied: Applied) = JsonObject().apply {
        addProperty("changed", applied.after.size)
        if (applied.after.isNotEmpty()) {
            val positions = applied.after.keys
            add("from", array(Pos(positions.minOf { it.x }, positions.minOf { it.y }, positions.minOf { it.z })))
            add("to", array(Pos(positions.maxOf { it.x }, positions.maxOf { it.y }, positions.maxOf { it.z })))
        }
        if (applied.skippedBlockEntities > 0) {
            addProperty("skipped", "${applied.skippedBlockEntities} blocks that hold data (chests, signs...) were left alone. Pass replace_block_entities only if the user wants them gone.")
        }
        if (applied.failed > 0) addProperty("failed", "${applied.failed} blocks did not end up as requested. The server may have refused them, or they cannot stay where they were put.")
        applied.interrupted?.let { addProperty("interrupted", it) }
    }

    private fun array(pos: Pos) = JsonArray().apply {
        add(pos.x)
        add(pos.y)
        add(pos.z)
    }
}
