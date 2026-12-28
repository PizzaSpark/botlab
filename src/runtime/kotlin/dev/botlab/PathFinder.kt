package dev.botlab

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class Cell(val x: Int, val y: Int, val z: Int)

/** Shortest walking route (A*): flat and diagonal steps, one block up, up to three down. */
class PathFinder(private val canStand: (Cell) -> Boolean, private val isOpen: (Cell) -> Boolean, private val limit: Int = 20_000) {

    /** [distance] must never be more than the real walking distance left to a goal. */
    fun find(start: Cell, distance: (Cell) -> Double, isGoal: (Cell) -> Boolean): List<Cell>? {
        val cost = hashMapOf(start to 0.0)
        val from = HashMap<Cell, Cell>()
        val done = HashSet<Cell>()
        val open = PriorityQueue<Pair<Double, Cell>>(compareBy { it.first })
        open.add(distance(start) to start)
        while (open.isNotEmpty() && done.size < limit) {
            val here = open.poll().second
            if (!done.add(here)) continue
            if (isGoal(here)) return generateSequence(here) { from[it] }.toList().asReversed()
            for ((next, price) in steps(here)) {
                val total = cost.getValue(here) + price
                if (total < (cost[next] ?: Double.MAX_VALUE)) {
                    cost[next] = total
                    from[next] = here
                    open.add(total + distance(next) to next)
                }
            }
        }
        return null
    }

    private fun steps(c: Cell): List<Pair<Cell, Double>> = buildList {
        for (dx in -1..1) for (dz in -1..1) {
            if (dx == 0 && dz == 0) continue
            val side = Cell(c.x + dx, c.y, c.z + dz)
            if (dx != 0 && dz != 0) {
                // Diagonals only on flat ground with both corners walkable, so nothing gets clipped.
                if (canStand(side) && canStand(Cell(c.x + dx, c.y, c.z)) && canStand(Cell(c.x, c.y, c.z + dz))) add(side to DIAGONAL)
                continue
            }
            if (canStand(side)) {
                add(side to 1.0)
                continue
            }
            val up = side.copy(y = c.y + 1)
            if (canStand(up) && isOpen(c.copy(y = c.y + 2))) add(up to 2.0)
            if (isOpen(side) && isOpen(up)) {
                val down = (1..3).map { side.copy(y = c.y - it) }.firstOrNull { canStand(it) || !isOpen(it) }
                if (down != null && canStand(down)) add(down to 1.0 + (c.y - down.y) * 0.5)
            }
        }
    }

    companion object {
        private val DIAGONAL = sqrt(2.0)

        fun distance(a: Cell, b: Cell): Double {
            val dx = abs(a.x - b.x)
            val dz = abs(a.z - b.z)
            return max(dx, dz) + (DIAGONAL - 1) * min(dx, dz)
        }
    }
}
