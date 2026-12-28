package examples;

import java.util.List;

import dev.botlab.Bot;
import dev.botlab.Game;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;

/** The smallest useful script: walks to every item lying nearby and picks it up. */
public class CollectBot implements Bot {
	@Override
	public void play(Game game) {
		while (true) {
			List<ItemEntity> items = game.droppedItems(16);
			if (items.isEmpty()) break;
			ItemEntity item = items.getFirst();
			game.setStatus("Fetching " + item.getItem().getHoverName().getString());
			game.walkTo(BlockPos.containing(item.getX(), item.getY() + 0.2, item.getZ()));
			if (!game.waitFor(40, () -> !item.isAlive())) throw game.fail("Couldn't pick that up");
			game.stats.add("Picked up");
		}
		game.say("All picked up");
	}
}
