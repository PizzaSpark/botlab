package dev.botlab

import dev.botlab.loader.PlayerActions
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot

/**
 * Everything a script can see and do. It plays through the same keys, clicks and camera turns a
 * person uses. `suspend` functions take game time; the others answer at once.
 */
class Game(private val run: BotRun, val stats: Stats) {
    val mc: Minecraft = Minecraft.getInstance()
    val player: LocalPlayer get() = mc.player ?: throw BotFailed("Not in a world")
    val level get() = mc.level ?: throw BotFailed("Not in a world")

    /** What the overlay says the bot is doing. */
    var status: String by stats::status

    // ------------------------------------------------------------ time

    suspend fun tick() = run.tick()

    suspend fun wait(ticks: Int) = repeat(ticks) { tick() }

    /** Waits until [done], for at most [ticks]. Returns whether it happened. */
    suspend fun waitFor(ticks: Int, done: () -> Boolean): Boolean {
        repeat(ticks) {
            if (done()) return true
            tick()
        }
        return done()
    }

    fun fail(message: String): Nothing = throw BotFailed(message)

    fun say(text: String) = player.sendSystemMessage(Component.literal("[BotLab] $text"))

    // ------------------------------------------------------------ world

    fun block(pos: BlockPos): BlockState = level.getBlockState(pos)

    /** The block space the player's feet are in. Farmland is slightly low, hence the nudge up. */
    val feet: BlockPos get() = BlockPos.containing(player.x, player.y + 0.2, player.z)

    /** Blocks around the player that match, nearest first. */
    fun findBlocks(radius: Int, height: Int = 4, matches: (BlockState) -> Boolean): List<BlockPos> {
        val here = feet
        return BlockPos.betweenClosedStream(here.offset(-radius, -height, -radius), here.offset(radius, height, radius))
            .filter { matches(block(it)) }.map { it.immutable() }.toList()
            .sortedBy { it.distSqr(here) }
    }

    fun droppedItems(radius: Double): List<ItemEntity> = level.entitiesForRendering()
        .filterIsInstance<ItemEntity>().filter { it.isAlive && it.distanceTo(player) < radius }
        .sortedBy { it.distanceTo(player) }

    fun center(pos: BlockPos): Vec3 = Vec3.atCenterOf(pos)

    /** Middle of the block's visible shape. */
    private fun aimPoint(pos: BlockPos, face: Direction?): Vec3 {
        val shape = block(pos).getShape(level, pos)
        if (shape.isEmpty) return center(pos)
        val box = shape.bounds()
        val middle = box.center
        val y = if (face == Direction.UP) box.maxY else middle.y
        return Vec3(pos.x + middle.x, pos.y + y, pos.z + middle.z)
    }

    // ------------------------------------------------------------ camera

    private var lookAt: (() -> Vec3)? = null
    private var lastFrame = 0L

    /** Called for every drawn frame, so the camera moves smoothly at any frame rate. */
    fun onFrame() {
        val now = System.nanoTime()
        val seconds = ((now - lastFrame) / 1e9).coerceIn(0.0, 0.05)
        lastFrame = now
        val target = lookAt ?: return
        if (mc.gui.screen() != null) return
        val (yaw, pitch) = offsetTo(target())
        // turn() takes mouse movement, which Minecraft scales by 0.15.
        player.turn(Angles.step(yaw, seconds) / 0.15, Angles.step(pitch, seconds) / 0.15)
    }

    private fun offsetTo(point: Vec3): Pair<Double, Double> {
        val d = point.subtract(player.eyePosition)
        return Angles.wrap(Angles.yaw(d.x, d.z) - player.yRot) to Angles.pitch(d.x, d.y, d.z) - player.xRot
    }

    /** Keeps turning towards a point until told otherwise. */
    fun look(point: () -> Vec3) {
        lookAt = point
    }

    fun stopLooking() {
        lookAt = null
    }

    /** The block under the crosshair, if it's in reach. */
    val crosshair: BlockHitResult?
        get() = (mc.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }

    /** Turns until the crosshair is on the block (and side, if given). False if something is in the way. */
    suspend fun aimAt(pos: BlockPos, face: Direction? = null): Boolean {
        look { aimPoint(pos, face) }
        return waitFor(30) { crosshair?.let { it.blockPos == pos && (face == null || it.direction == face) } == true }
    }

    // ------------------------------------------------------------ hands

    private val actions = mc as PlayerActions

    /** Breaks a block the way a player does. Returns whether it's gone. */
    suspend fun breakBlock(pos: BlockPos): Boolean {
        val before = block(pos).block
        if (!aimAt(pos)) return false
        actions.`botlab$attack`()
        tick()
        if (block(pos).block != before) return true
        return try {
            mc.options.keyAttack.setDown(true)
            waitFor(200) { block(pos).block != before }
        } finally {
            mc.options.keyAttack.setDown(false)
        }
    }

    /** Right-clicks a block with whatever is in hand. */
    suspend fun useOn(pos: BlockPos, face: Direction? = null): Boolean {
        if (!aimAt(pos, face)) return false
        actions.`botlab$use`()
        tick()
        return true
    }

    // ------------------------------------------------------------ items

    val items: List<ItemStack> get() = player.inventory.nonEquipmentItems

    fun count(item: Item): Int = items.filter { it.`is`(item) }.sumOf { it.count }

    val freeSlots: Int get() = items.count { it.isEmpty }

    /** Puts an item in hand, moving it to the hotbar if needed. False if there is none. */
    suspend fun hold(item: Item): Boolean {
        if (player.mainHandItem.`is`(item)) return true
        val slot = items.indexOfFirst { it.`is`(item) }
        if (slot < 0) return false
        if (Inventory.isHotbarSlot(slot)) {
            player.inventory.selectedSlot = slot
        } else {
            val hotbar = player.inventory.suitableHotbarSlot
            mc.gameMode!!.handleContainerInput(player.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, player)
            player.inventory.selectedSlot = hotbar
        }
        tick()
        return player.mainHandItem.`is`(item)
    }

    /** Walks to a chest, barrel or similar and opens it. */
    suspend fun open(pos: BlockPos) {
        walkNear(pos, 3.5)
        if (!useOn(pos)) fail("Can't get a clear look at the chest at ${pos.toShortString()}")
        if (!waitFor(60) { player.containerMenu !== player.inventoryMenu }) fail("The chest at ${pos.toShortString()} didn't open")
        wait(5)
    }

    /** Shift-clicks matching stacks into the open container. Returns how many items moved. */
    suspend fun deposit(matches: (ItemStack) -> Boolean): Int {
        val menu = player.containerMenu
        var moved = 0
        for (slot in menu.slots.filter { it.container === player.inventory }) {
            val stack = slot.item
            if (stack.isEmpty || !matches(stack)) continue
            val before = stack.count
            mc.gameMode!!.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE, player)
            wait(3)
            if (player.containerMenu !== menu) fail("The chest closed while storing")
            moved += before - slot.item.count
        }
        return moved
    }

    suspend fun close() {
        player.closeContainer()
        wait(3)
    }

    // ------------------------------------------------------------ walking

    private fun isOpen(c: Cell): Boolean {
        val pos = BlockPos(c.x, c.y, c.z)
        val state = block(pos)
        return state.getCollisionShape(level, pos).isEmpty && state.fluidState.isEmpty
    }

    private fun canStand(c: Cell): Boolean {
        if (!isOpen(c) || !isOpen(c.copy(y = c.y + 1))) return false
        val below = BlockPos(c.x, c.y - 1, c.z)
        val shape = block(below).getCollisionShape(level, below)
        return !shape.isEmpty && shape.bounds().let { it.maxY > 0.8 && it.maxY <= 1.0 && it.xsize > 0.8 && it.zsize > 0.8 }
    }

    private fun cell(pos: BlockPos) = Cell(pos.x, pos.y, pos.z)

    suspend fun walkTo(pos: BlockPos) {
        val goal = cell(pos)
        walk("(${pos.toShortString()})", { PathFinder.distance(it, goal) }) { it == goal }
    }

    /** Walks until the block is within [reach] of the player's eyes. */
    suspend fun walkNear(pos: BlockPos, reach: Double) {
        val target = center(pos)
        fun eyes(c: Cell) = Vec3(c.x + 0.5, c.y + player.eyeHeight.toDouble(), c.z + 0.5).distanceTo(target)
        if (player.eyePosition.distanceTo(target) <= reach) return
        // Aim for a little closer than asked: the player stops near the middle of a block, not on it.
        walk("(${pos.toShortString()})", { (eyes(it) - reach).coerceAtLeast(0.0) }) { eyes(it) <= reach - 0.4 }
    }

    private suspend fun walk(name: String, distance: (Cell) -> Double, isGoal: (Cell) -> Boolean) {
        repeat(4) {
            val path = PathFinder(::canStand, ::isOpen).find(cell(feet), distance, isGoal) ?: fail("No way to walk to $name")
            if (follow(path)) return
        }
        fail("Got stuck walking to $name")
    }

    private suspend fun follow(path: List<Cell>): Boolean {
        try {
            var stuck = 0
            var index = if (path.size > 1) 1 else 0
            while (index < path.size) {
                val step = path[index]
                val dx = step.x + 0.5 - player.x
                val dz = step.z + 0.5 - player.z
                val last = index == path.lastIndex
                if (hypot(dx, dz) < (if (last) 0.3 else 0.45) && player.y > step.y - 0.4 && player.y < step.y + 0.6) {
                    index++
                    continue
                }
                if (hypot(dx, dz) > 2.5) return false // pushed off the route: plan again
                val ahead = path[minOf(index + 2, path.lastIndex)]
                if (hypot(ahead.x + 0.5 - player.x, ahead.z + 0.5 - player.z) > 1.0) {
                    look { Vec3(ahead.x + 0.5, ahead.y + 0.9, ahead.z + 0.5) }
                } else {
                    stopLooking()
                }
                val keys = Angles.keys(player.yRot.toDouble(), Angles.yaw(dx, dz)).toMutableSet()
                if (step.y > player.y + 0.6 && player.onGround() && hypot(dx, dz) < 1.3) keys += Move.JUMP
                press(keys)
                val x = player.x
                val z = player.z
                tick()
                stuck = if (hypot(player.x - x, player.z - z) < 0.02) stuck + 1 else 0
                if (stuck > 30) return false
            }
            return true
        } finally {
            release()
        }
    }

    fun press(keys: Set<Move>) {
        val options = mc.options
        options.keyUp.setDown(Move.FORWARD in keys)
        options.keyDown.setDown(Move.BACK in keys)
        options.keyLeft.setDown(Move.LEFT in keys)
        options.keyRight.setDown(Move.RIGHT in keys)
        options.keyJump.setDown(Move.JUMP in keys)
    }

    /** Lets go of every key. */
    fun release() {
        press(emptySet())
        mc.options.keyAttack.setDown(false)
        mc.options.keyUse.setDown(false)
    }
}
