package dev.botlab

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class RuntimeTest {
    @Test
    fun `script pauses between ticks and finishes`() {
        val seen = mutableListOf<Int>()
        val run = BotRun { repeat(3) { seen += it; tick() } }
        run.step()
        assertEquals(listOf(0), seen)
        repeat(3) { run.step() }
        assertEquals(listOf(0, 1, 2), seen)
        assertTrue(run.result!!.isSuccess)
    }

    @Test
    fun `stopping runs finally blocks at once`() {
        var cleaned = false
        val run = BotRun { try { while (true) tick() } finally { cleaned = true } }
        run.step()
        run.stop("test")
        assertTrue(cleaned)
        assertTrue(run.result!!.exceptionOrNull() is BotStopped)
    }

    @Test
    fun `a script that swallows the stop still ends`() {
        val run = BotRun { while (true) try { tick() } catch (_: BotStopped) { break } }
        run.step()
        run.stop("test")
        assertTrue(run.result != null)
    }

    @Test
    fun `aiming never overshoots and gets there`() {
        var left = Angles.wrap(170.0 - -170.0)
        assertEquals(-20.0, left, 1e-9)
        repeat(60) {
            val step = Angles.step(left, 1 / 60.0)
            assertTrue(abs(step) <= abs(left))
            left -= step
        }
        assertEquals(0.0, left, 0.01)
    }

    @Test
    fun `keys match the direction`() {
        assertEquals(setOf(Move.FORWARD), Angles.keys(0.0, 10.0))
        assertEquals(setOf(Move.RIGHT), Angles.keys(0.0, 90.0))
        assertEquals(setOf(Move.BACK), Angles.keys(170.0, -10.0))
        assertEquals(setOf(Move.FORWARD, Move.LEFT), Angles.keys(0.0, -45.0))
    }

    @Test
    fun `paths are as short as a brute force search`() {
        val random = Random(7)
        repeat(200) {
            val blocked = (0 until 81).filter { random.nextInt(100) < 30 }.map { Cell(it % 9, 0, it / 9) }.toSet() - Cell(0, 0, 0)
            val stand = { c: Cell -> c.y == 0 && c.x in 0..8 && c.z in 0..8 && c !in blocked }
            // Walls are three high, and there is no floor to drop to outside.
            val open = { c: Cell -> c.x in 0..8 && c.z in 0..8 && Cell(c.x, 0, c.z) !in blocked }
            val goal = Cell(8, 0, 8)
            val path = PathFinder(stand, open).find(Cell(0, 0, 0), { PathFinder.distance(it, goal) }) { it == goal }
            val best = bruteForce(stand, goal)
            if (best == null) assertNull(path)
            else assertEquals(best, path!!.zipWithNext { a, b -> PathFinder.distance(a, b) }.sum(), 1e-6)
        }
    }

    /** Bellman-Ford: relax every edge until nothing changes. */
    private fun bruteForce(stand: (Cell) -> Boolean, goal: Cell): Double? {
        val cost = hashMapOf(Cell(0, 0, 0) to 0.0)
        do {
            var changed = false
            for ((c, price) in cost.toMap()) for (dx in -1..1) for (dz in -1..1) {
                val n = Cell(c.x + dx, 0, c.z + dz)
                if (!stand(n) || !stand(Cell(c.x + dx, 0, c.z)) || !stand(Cell(c.x, 0, c.z + dz))) continue
                val total = price + PathFinder.distance(c, n)
                if (total < (cost[n] ?: Double.MAX_VALUE) - 1e-9) { cost[n] = total; changed = true }
            }
        } while (changed)
        return cost[goal]
    }
}
