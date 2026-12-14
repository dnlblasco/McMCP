package io.github.dnlblasco.mcmcp.game.path

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Cell(val x: Int, val y: Int, val z: Int)

enum class Material {
    /** The player can move through it. */
    OPEN,

    /** The player can stand on it but not move through it. */
    SOLID,

    /** The player should neither enter it nor stand on it: lava, water, fences, unloaded chunks. */
    BLOCKED,
}

fun interface Terrain {
    fun material(x: Int, y: Int, z: Int): Material
}

/** Where the player wants to be: within [range] blocks of a column, and optionally near a height. */
data class Goal(val x: Int, val y: Int?, val z: Int, val range: Int) {
    fun isReached(cell: Cell) =
        (cell.x - x) * (cell.x - x) + (cell.z - z) * (cell.z - z) <= range * range &&
            (y == null || abs(cell.y - y) <= max(1, range))

    fun estimate(cell: Cell): Double {
        val dx = abs(cell.x - x)
        val dz = abs(cell.z - z)
        val flat = max(dx, dz) + (DIAGONAL - 1) * min(dx, dz)
        return max(0.0, flat - range * DIAGONAL) + if (y == null) 0.0 else 0.5 * max(0, abs(cell.y - y) - max(1, range))
    }
}

private const val DIAGONAL = 1.414
private const val MAX_DROP = 3

/**
 * A* over the cells a player can stand in, walking, climbing one block steps and dropping down up to three.
 * The search is incremental so that it can be spread over several game ticks.
 */
class PathSearch(
    private val terrain: Terrain,
    start: Cell,
    private val goal: Goal,
    private val maxNodes: Int = 60_000,
) {
    private class Node(val cell: Cell, val cost: Double, val parent: Node?, val estimate: Double)

    private val open = PriorityQueue<Node>(compareBy { it.cost + it.estimate })
    private val best = HashMap<Cell, Double>()
    private var closest = Node(start, 0.0, null, goal.estimate(start))
    private var expanded = 0

    /** Cells to walk through, without the starting one. Only valid once [advance] returned true. */
    var path: List<Cell> = emptyList()
        private set

    /** Whether [path] ends at the goal. If not, it ends at the closest cell that could be reached. */
    var complete = false
        private set

    init {
        open += closest
        best[start] = 0.0
    }

    /** Expands up to [nodes] nodes and returns whether the search is over. */
    fun advance(nodes: Int): Boolean {
        repeat(nodes) {
            val node = open.poll()
            if (node == null || expanded >= maxNodes) return finish(closest)
            if (node.cost > best.getValue(node.cell)) return@repeat
            if (goal.isReached(node.cell)) {
                complete = true
                return finish(node)
            }
            expanded++
            if (node.estimate < closest.estimate) closest = node
            neighbours(node.cell) { cell, stepCost ->
                val cost = node.cost + stepCost
                if (cost < (best[cell] ?: Double.MAX_VALUE)) {
                    best[cell] = cost
                    open += Node(cell, cost, node, goal.estimate(cell))
                }
            }
        }
        return false
    }

    private fun finish(end: Node): Boolean {
        path = generateSequence(end) { it.parent }.map { it.cell }.toList().asReversed().drop(1)
        open.clear()
        return true
    }

    private fun open(x: Int, y: Int, z: Int) = terrain.material(x, y, z) == Material.OPEN
    private fun body(x: Int, y: Int, z: Int) = open(x, y, z) && open(x, y + 1, z)
    private fun floor(x: Int, y: Int, z: Int) = terrain.material(x, y - 1, z) == Material.SOLID

    private inline fun neighbours(from: Cell, add: (Cell, Double) -> Unit) {
        val (x, y, z) = from
        for (dx in -1..1) for (dz in -1..1) {
            if (dx == 0 && dz == 0) continue
            val nx = x + dx
            val nz = z + dz
            if (dx != 0 && dz != 0) {
                // Diagonals only on flat ground and without cutting corners.
                if (body(nx, y, nz) && floor(nx, y, nz) && body(nx, y, z) && body(x, y, nz) && floor(nx, y, z) && floor(x, y, nz)) {
                    add(Cell(nx, y, nz), DIAGONAL)
                }
            } else if (body(nx, y, nz)) {
                for (drop in 0..MAX_DROP) {
                    if (!open(nx, y - drop, nz)) break
                    if (floor(nx, y - drop, nz)) {
                        add(Cell(nx, y - drop, nz), 1.0 + 0.6 * drop)
                        break
                    }
                }
            } else if (open(x, y + 2, z) && body(nx, y + 1, nz) && floor(nx, y + 1, nz)) {
                add(Cell(nx, y + 1, nz), 2.0)
            }
        }
    }
}
