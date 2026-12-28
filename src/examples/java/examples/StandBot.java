package examples;

import dev.botlab.Bot;
import dev.botlab.Game;

/** Stands still until you stop it. The smallest script there is, and what the game test runs on a server. */
public class StandBot implements Bot {
	@Override
	public void play(Game game) {
		game.setStatus("Standing around");
		while (true) game.tick();
	}
}
