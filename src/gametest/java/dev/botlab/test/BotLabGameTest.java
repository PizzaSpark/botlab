package dev.botlab.test;

import dev.botlab.loader.BotLabLoader;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

/** Plays the example bots in a real world: walking around a wall, picking up, reloading, stopping. */
public class BotLabGameTest implements FabricClientGameTest {
	private static final String LOCK = "pizzaspark:automation";

	private ClientGameTestContext game;
	private TestSingleplayerContext world;
	private BlockPos at;

	@Override
	public void runTest(ClientGameTestContext context) {
		game = context;
		expect("both example bots are found", bot("list", "").contains("collect") && bot("list", "").contains("kotlincollect"));
		expect("needs a world", bot("start", "collect").equals("Join a world first."));
		ObjectShare share = FabricLoader.getInstance().getObjectShare();

		try (TestSingleplayerContext opened = game.worldBuilder().create()) {
			world = opened;
			game.waitTicks(40);
			at = game.computeOnClient(mc -> mc.player.blockPosition());
			run("gamemode survival @a");
			run("kill @e[type=item]");
			// A wall between the player and the items, so it has to find a way round.
			run("fill " + pos(-3, 0, 3) + " " + pos(3, 2, 3) + " stone");
			dropDiamonds();

			// Another mod is busy: BotLab must not start.
			share.put(LOCK, "someone-else");
			expect("respects the shared lock", bot("start", "collect").contains("already doing something"));
			share.remove(LOCK);

			expect("starts", bot("start", "collect").equals("Started collect."));
			expect("takes the lock", "botlab".equals(share.get(LOCK)));
			game.waitTicks(15);
			game.takeScreenshot("botlab-1-walking");
			String reloaded = bot("reload", "");
			expect("reload keeps the bot going: " + reloaded, reloaded.endsWith("Started collect."));
			finishCollecting(5);
			expect("releases the lock", share.get(LOCK) == null);
			expect("lets go of the keys", game.computeOnClient(mc -> {
				Options keys = mc.options;
				return !keys.keyUp.isDown() && !keys.keyLeft.isDown() && !keys.keyRight.isDown() && !keys.keyDown.isDown();
			}));

			run("tp @a " + pos(0, 0, 0));
			dropDiamonds();
			expect("a Kotlin script starts", bot("start", "kotlincollect").equals("Started kotlincollect."));
			finishCollecting(10);

			// Walled in: says so and stops, instead of walking into the wall forever.
			run("tp @a " + pos(0, 0, 0));
			run("fill " + pos(-1, 0, -1) + " " + pos(1, 2, 1) + " stone outline");
			run("fill " + pos(0, 0, 0) + " " + pos(0, 2, 0) + " air");
			run("summon item " + pos(5, 0, 0) + " {Item:{id:\"minecraft:diamond\"}}");
			game.waitTicks(20);
			bot("start", "collect");
			game.waitTicks(20);
			String status = bot("status", "");
			expect("gives up when walled in: " + status, status.contains("No way to walk"));
		}
	}

	private void dropDiamonds() {
		run("summon item " + pos(0, 0, 6) + " {Item:{id:\"minecraft:diamond\",count:3}}");
		run("summon item " + pos(4, 0, 7) + " {Item:{id:\"minecraft:diamond\",count:2}}");
		game.waitTicks(30);
	}

	private void finishCollecting(int total) {
		game.waitFor(mc -> !BotLabLoader.isBotRunning(), 400);
		int diamonds = game.computeOnClient(mc -> mc.player.getInventory().countItem(Items.DIAMOND));
		expect("picked everything up: " + diamonds + ", " + bot("status", ""), diamonds == total);
	}

	private String bot(String command, String argument) {
		return game.computeOnClient(mc -> BotLabLoader.command(command, argument));
	}

	private void run(String command) {
		world.getServer().runCommand(command);
	}

	private String pos(int x, int y, int z) {
		return (at.getX() + x) + " " + (at.getY() + y) + " " + (at.getZ() + z);
	}

	private static void expect(String what, boolean ok) {
		if (!ok) throw new AssertionError(what);
	}
}
