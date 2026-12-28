package examples

import dev.botlab.Bot
import dev.botlab.Game
import net.minecraft.core.BlockPos

/** The same script as CollectBot, in Kotlin. Needs the Fabric Language Kotlin mod. */
class KotlinCollectBot : Bot {
    override fun play(game: Game) = with(game) {
        while (true) {
            val item = droppedItems(16.0).firstOrNull() ?: break
            status = "Fetching ${item.item.hoverName.string}"
            walkTo(BlockPos.containing(item.x, item.y + 0.2, item.z))
            if (waitFor(40) { !item.isAlive }) stats.add("Picked up") else throw fail("Couldn't pick that up")
        }
        say("All picked up")
    }
}
