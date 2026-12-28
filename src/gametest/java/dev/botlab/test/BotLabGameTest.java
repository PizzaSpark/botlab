package dev.botlab.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import dev.botlab.loader.BotLabLoader;
import dev.botlab.loader.ServerPermission;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ChatScreen;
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

		try (TestSingleplayerContext opened = game.worldBuilder().create()) {
			world = opened;
			game.waitTicks(40);
			at = game.computeOnClient(mc -> mc.player.blockPosition());
			run("gamemode survival @a");

			part("walking", this::testWalking);
			part("hands", this::testHands);
			part("events", this::testEvents);
			part("screen", this::testScreen);
			part("several", this::testSeveral);
			part("files", this::testScriptFiles);
		}
		testServers();
	}

	/** On a real server connection, nothing starts until that server says so. */
	private void testServers() {
		String only = System.getenv("BOTLAB_TEST");
		if (only != null && !only.contains("servers")) return;
		if (!agreedToEula()) {
			BotLabLoader.LOG.warn("SKIPPED the server test: put eula=true in scripts.local.properties if you agree to the Minecraft EULA");
			return;
		}
		Path setting = FabricLoader.getInstance().getConfigDir().resolve("botlab-server.properties");
		try (TestDedicatedServerContext server = game.worldBuilder().createServer()) {
			Files.deleteIfExists(setting);
			if (!asksServers()) {
				visit(server, () -> testGitHubVersion(server));
				return;
			}
			visit(server, () -> {
				expect("servers don't allow scripts by default", refused("start", "collect"));
				expect("F8 is refused too", refused("toggle", ""));
				expect("nothing runs", !game.computeOnClient(mc -> BotLabLoader.isBotRunning()));
				expect("the setting is written, turned off", Files.readString(setting).contains("allow-scripts=false"));
			});

			Files.writeString(setting, "allow-scripts=true");
			visit(server, () -> {
				String started = bot("start", "stand");
				expect("starts where the server allows it: " + started, started.equals("Started stand."));
				game.waitTicks(20);
				expect("keeps running", game.computeOnClient(mc -> BotLabLoader.isBotRunning()));
				expect("reloading keeps the permission", bot("reload", "").endsWith("Started stand."));

				server.runOnServer(it -> it.getPlayerList().getPlayers().forEach(player -> ServerPlayNetworking.send(player, new ServerPermission.Allow(false))));
				game.waitFor(mc -> !BotLabLoader.isBotRunning(), 100);
				String status = bot("status", "");
				expect("stops when the server takes it back: " + status, status.contains("no longer allows"));
				expect("and can't start again", refused("start", "stand"));
				server.runOnServer(it -> it.getPlayerList().getPlayers().forEach(player -> ServerPlayNetworking.send(player, new ServerPermission.Allow(true))));
				game.waitTicks(10);
				expect("allowed again", bot("start", "stand").equals("Started stand."));
				bot("stop", "");
			});

			// The permission from the last visit must not carry over.
			Files.writeString(setting, "allow-scripts=false");
			visit(server, () -> expect("joining again asks again", refused("start", "stand")));
		} catch (Exception e) {
			throw new AssertionError("Server test failed", e);
		}
	}

	/** Built with -Pedition=github: runs without being allowed, but a server can still say no. */
	private void testGitHubVersion(TestDedicatedServerContext server) {
		expect("starts without asking", bot("start", "stand").equals("Started stand."));
		game.waitTicks(20);
		expect("keeps running", game.computeOnClient(mc -> BotLabLoader.isBotRunning()));
		server.runOnServer(it -> it.getPlayerList().getPlayers().forEach(player -> ServerPlayNetworking.send(player, new ServerPermission.Allow(false))));
		game.waitFor(mc -> !BotLabLoader.isBotRunning(), 100);
		expect("a server can say no", refused("start", "stand"));
	}

	private static boolean asksServers() {
		return FabricLoader.getInstance().getModContainer("botlab").orElseThrow().getMetadata().getCustomValue("botlab:asks_servers").getAsString().equals("true");
	}

	private static boolean agreedToEula() {
		try {
			return Files.readString(FabricLoader.getInstance().getGameDir().resolve("eula.txt")).contains("eula=true");
		} catch (IOException e) {
			return false;
		}
	}

	private interface Visit {
		void run() throws Exception;
	}

	private void visit(TestDedicatedServerContext server, Visit visit) throws Exception {
		try (TestDedicatedServerConnection connection = server.connect()) {
			game.waitTicks(20);
			visit.run();
		}
	}

	private boolean refused(String command, String argument) {
		return bot(command, argument).startsWith("This server hasn't allowed");
	}

	/** Set BOTLAB_TEST to a part's name to run only that one while working on it. */
	private void part(String name, Runnable test) {
		String only = System.getenv("BOTLAB_TEST");
		if (only != null && !only.contains(name)) return;
		run("fill " + pos(-8, 0, -8) + " " + pos(8, 4, 8) + " air");
		// Grass turns to dirt under the stone that other parts put on it.
		run("fill " + pos(-8, -1, -8) + " " + pos(8, -1, 8) + " grass_block");
		run("kill @e[type=!player]");
		run("clear @a");
		run("effect clear @a");
		run("tp @a " + pos(0, 0, 0) + " 0 0");
		game.waitTicks(10);
		test.run();
	}

	private void testWalking() {
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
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

	private void testHands() {
		run("item replace entity @a hotbar.2 with diamond 5");
		run("item replace entity @a hotbar.4 with snowball 3");
		run("item replace entity @a hotbar.5 with golden_apple");
		run("summon pig " + pos(0, 0, 2) + " {NoAI:1b}");
		run("summon sheep " + pos(0, 0, 7) + " {NoAI:1b}");
		run("fill " + pos(-3, 0, 5) + " " + pos(3, 3, 5) + " stone");
		game.waitTicks(20);
		bot("start", "handstest");
		game.waitFor(mc -> !BotLabLoader.isBotRunning(), 600);
		String status = bot("status", "");
		expect("mobs, chat, keys and hands: " + status, status.contains("finished"));
	}

	private void testEvents() {
		bot("start", "eventstest");
		game.waitTicks(5);
		run("say ping");
		game.waitTicks(30);
		expectCount("answers chat, and hears its answer once", "Pong 1");
		// "ping" and "pong". Its own say() isn't a line, or it would answer itself forever.
		expectCount("doesn't hear itself talking", "Lines 2");
		run("damage @p 4 generic");
		game.waitTicks(10);
		expectCount("notices damage", "Damage 4");
		run("setblock " + pos(2, 0, 0) + " gold_block");
		game.waitTicks(5);
		run("setblock " + pos(2, 0, 0) + " air");
		game.waitTicks(5);
		expectCount("notices a new block", "Gold 1");
		expectCount("and when it's gone", "Gold gone 1");
		game.getInput().pressKey(InputConstants.KEY_G);
		game.waitTicks(5);
		expectCount("notices a key", "Key 1");
		game.setScreen(() -> new ChatScreen("", false));
		game.getInput().pressKey(InputConstants.KEY_G);
		game.waitTicks(5);
		game.setScreen(() -> null);
		expectCount("ignores typing in chat", "Key 1");
		run("say quit");
		game.waitFor(mc -> !BotLabLoader.isBotRunning(), 100);
		String status = bot("status", "");
		expect("a handler can end the script: " + status, status.contains("told to quit"));
	}

	private void testScreen() {
		run("scoreboard objectives add side dummy {text:\"SKYBLOCK\",color:\"gold\"}");
		run("scoreboard objectives setdisplay sidebar side");
		run("team add line");
		// Servers write their lines this way: the text is in the team, not in the name.
		run("team modify line prefix {text:\"Purse: \",color:\"green\"}");
		run("team join line 1,234");
		run("scoreboard players set 1,234 side 9");
		run("scoreboard players set Coins side 3");
		run("setblock " + pos(0, 0, 2) + " chest{CustomName:\"Bazaar\"}");
		run("item replace block " + pos(0, 0, 2) + " container.3 with wheat[custom_name={text:\"Wheat\",color:\"red\"},lore=[{text:\"Price: 6 coins\"}]]");
		run("item replace block " + pos(0, 0, 2) + " container.5 with stone");
		run("item replace block " + pos(0, 0, 2) + " container.7 with apple 64");
		run("item replace block " + pos(0, 0, 2) + " container.8 with apple 6");
		game.waitTicks(20);
		bot("start", "screentest");
		game.waitFor(mc -> !BotLabLoader.isBotRunning(), 600);
		String status = bot("status", "");
		expect("sidebar, menus and screenshots: " + status, status.contains("finished"));
	}

	private void testSeveral() {
		dropDiamonds();
		bot("start", "eventstest");
		bot("start", "collect");
		game.waitTicks(10);
		expect("two at once: " + bot("status", ""), bot("status", "").split("\n").length == 2);
		game.takeScreenshot("botlab-2-two-at-once");
		bot("start", "kotlincollect");
		game.waitTicks(3);
		String status = bot("status", "");
		expect("only one gets the controls: " + status, !status.contains("kotlincollect") && status.contains("collect for"));
		expect("stops one by name", bot("stop", "eventstest").contains("eventstest") && bot("status", "").split("\n").length == 1);
		expect("knows what isn't running", bot("stop", "eventstest").equals("eventstest isn't running."));
		finishCollecting(5);
		// The controls are free again.
		run("tp @a " + pos(0, 0, 0));
		dropDiamonds();
		bot("start", "kotlincollect");
		game.waitTicks(3);
		expect("the next one can play: " + bot("status", ""), bot("status", "").startsWith("kotlincollect for"));
		bot("start", "eventstest");
		bot("toggle", "");
		expect("F8 stops all", !game.computeOnClient(mc -> BotLabLoader.isBotRunning()));
		bot("toggle", "");
		expect("F8 starts them again: " + bot("status", ""), bot("status", "").split("\n").length == 2);
		String reloaded = bot("reload", "");
		expect("both survive a reload: " + reloaded, bot("status", "").split("\n").length == 2);
		bot("stop", "");
		expect("stop stops all", !game.computeOnClient(mc -> BotLabLoader.isBotRunning()));
	}

	/** Scripts as plain .java files, the way players without build tools write them. */
	private void testScriptFiles() {
		Path folder = FabricLoader.getInstance().getGameDir().resolve("botlab/bots");
		Path hopper = folder.resolve("HopperBot.java");
		Path broken = folder.resolve("BrokenBot.java");
		Path helper = folder.resolve("tools/Words.java");
		try {
			for (Path file : List.of(hopper, broken, helper)) Files.deleteIfExists(file);
			expect("makes a script", bot("new", "hopper").startsWith("Made HopperBot.java"));
			expect("doesn't overwrite it", bot("new", "Hopper").contains("already exists"));
			expect("wants a normal name", bot("new", "../x").contains("letters and numbers"));
			long start = System.nanoTime();
			String loaded = bot("reload", "");
			System.out.println("[BotLab test] reload with a .java script took " + (System.nanoTime() - start) / 1_000_000 + " ms");
			expect("finds it: " + loaded, loaded.contains("hopper"));
			bot("start", "hopper");
			game.waitTicks(3);
			expect("runs it: " + bot("status", ""), bot("status", "").contains("Hello!"));

			Files.writeString(broken, "import dev.botlab.*;\n\npublic class BrokenBot implements Bot {\n	public void play(Game game) {\n		game.jumpp();\n	}\n}\n");
			String leftOut = bot("reload", "");
			expect("says which line is wrong: " + leftOut, leftOut.contains("BrokenBot.java line 5") && leftOut.contains("jumpp"));
			expect("the others still load: " + leftOut, leftOut.startsWith("Loaded version") && leftOut.endsWith("Started hopper."));
			String good = Files.readString(hopper);
			Files.writeString(hopper, good.replace("game.tick();", "game.tick()"));
			String failed = bot("reload", "");
			expect("a script that worked keeps its old version: " + failed, failed.contains("still using the old version") && failed.contains("HopperBot.java line"));
			game.waitTicks(3);
			expect("and keeps running", bot("status", "").contains("Hello!"));
			Files.writeString(hopper, good);
			Files.writeString(broken, "import dev.botlab.*;\n\npublic class BrokenBot implements Bot {\n	public void play(Game game) {\n		String nothing = null;\n		nothing.length();\n	}\n}\n");
			bot("reload", "");
			bot("start", "broken");
			game.waitTicks(3);
			game.takeScreenshot("botlab-3-crash");
			bot("stop", "hopper");
			bot("start", "broken");
			game.waitTicks(3);
			expect("says where a script crashed: " + bot("status", ""), bot("status", "").contains("crashed at BrokenBot.java line 6"));
			bot("start", "hopper");

			bot("watch", "");
			game.waitTicks(25);
			Files.createDirectories(helper.getParent());
			Files.writeString(helper, "package tools;\n\npublic class Words {\n	public static String hello() {\n		return \"From another file\";\n	}\n}\n");
			Files.writeString(hopper, Files.readString(hopper).replace("\"Hello!\"", "tools.Words.hello()"));
			game.waitTicks(60);
			expect("reloads on save, across files: " + bot("status", ""), bot("status", "").contains("From another file"));
			bot("watch", "");
			game.setScreen(() -> new ChatScreen("/bot ", false));
			game.getInput().typeChars("start ");
			game.waitTicks(10);
			game.takeScreenshot("botlab-4-completion");
			game.setScreen(() -> null);
			bot("stop", "");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} finally {
			for (Path file : List.of(hopper, broken, helper)) file.toFile().delete();
			helper.getParent().toFile().delete();
		}
	}

	private void expectCount(String what, String count) {
		String status = bot("status", "");
		expect(what + ": " + status, (status + ",").contains(count + ","));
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
