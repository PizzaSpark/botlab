package examples

import dev.botlab.Bot
import dev.botlab.Game
import net.minecraft.core.BlockPos

/** The smallest useful script: walks to every item lying nearby and picks it up. */
class CollectBot : Bot {
    override val description = "Picks up items lying nearby"

    override suspend fun Game.play() {
        while (true) {
            val item = droppedItems(16.0).firstOrNull() ?: break
            status = "Fetching ${item.item.hoverName.string}"
            walkTo(BlockPos.containing(item.x, item.y + 0.2, item.z))
            if (waitFor(40) { !item.isAlive }) stats.add("Picked up") else fail("Couldn't pick that up")
        }
        say("All picked up")
    }
}
