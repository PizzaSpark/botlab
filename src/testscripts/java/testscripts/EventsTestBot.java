package testscripts;

import com.mojang.blaze3d.platform.InputConstants;
import dev.botlab.Bot;
import dev.botlab.Game;
import net.minecraft.world.level.block.Blocks;

/** Counts every kind of event while the game test causes them. */
public class EventsTestBot implements Bot {
	@Override
	public void play(Game game) {
		game.onChat(line -> {
			game.stats.add("Lines");
			game.say("heard a line"); // must not count as a line itself
			if (line.contains("ping")) {
				game.waitTicks(5); // handlers may wait
				game.chat("pong");
			}
			if (line.contains("pong")) game.stats.add("Pong");
			if (line.contains("quit")) throw game.fail("told to quit");
		});
		game.onDamage(amount -> game.stats.add("Damage", Math.round(amount)));
		game.onKey(InputConstants.KEY_G, () -> game.stats.add("Key"));
		game.onBlockChange(change -> {
			if (change.after().is(Blocks.GOLD_BLOCK)) game.stats.add("Gold");
			if (change.before().is(Blocks.GOLD_BLOCK)) game.stats.add("Gold gone");
		});
		game.setStatus("Listening");
		while (true) game.tick();
	}
}
