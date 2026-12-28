package dev.botlab;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.google.gson.JsonObject;
import dev.botlab.loader.BotLabLoader;
import dev.botlab.loader.BotRuntime;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.jspecify.annotations.Nullable;

/** The reloadable part of BotLab: finds the bots, starts and stops them, and logs each run. */
public final class BotLab implements BotRuntime, BotRuntime.Factory {
	private static final String LAB_WORLD = "botlab";
	/** Shared with our other mods, so only one of them plays at a time. */
	private static final String LOCK = "pizzaspark:automation";
	/** Kept in the system properties so it survives a reload. */
	private static final String LAST_BOT = "botlab.lastBot";

	private record Active(BotRun run, Game game, Stats stats) {
	}

	private final Map<String, Bot> bots = new TreeMap<>();
	/** Classes that couldn't load because Kotlin isn't installed. */
	private final Set<String> skipped = new TreeSet<>();
	private Path folder;
	@Nullable
	private Active active;
	private String lastEnd = "nothing has run yet";

	@Override
	public BotRuntime create(Path folder, ClassLoader loader, Set<String> classes) throws ReflectiveOperationException {
		this.folder = folder;
		for (String name : classes) {
			if (name.startsWith("dev.botlab.") || name.contains("$")) continue;
			try {
				Class<?> type = loader.loadClass(name);
				if (!Bot.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())) continue;
				Bot bot = (Bot) type.getDeclaredConstructor().newInstance();
				bots.put(bot.getName(), bot);
			} catch (InvocationTargetException | LinkageError e) {
				// Without Kotlin installed, scripts written in it are skipped, so the others still work.
				if (!needsKotlin(e instanceof InvocationTargetException ? e.getCause() : e)) throw e;
				skipped.add(name.substring(name.lastIndexOf('.') + 1));
			}
		}
		return this;
	}

	private static boolean needsKotlin(@Nullable Throwable error) {
		return error instanceof NoClassDefFoundError && error.getMessage() != null && error.getMessage().startsWith("kotlin/");
	}

	@Override
	@Nullable
	public String getRunning() {
		return active == null ? null : active.stats().getBot();
	}

	@Override
	public String handle(String command, String argument) {
		return switch (command) {
			case "list" -> list();
			case "start" -> start(argument);
			case "stop" -> active == null ? "No bot is running." : stop("stopped");
			case "toggle" -> active != null ? stop("stopped") : start(System.getProperty(LAST_BOT, ""));
			case "status" -> status();
			case "command" -> sendCommand(argument);
			case "lab" -> openLab();
			default -> "Unknown action. Use list, start <bot>, stop, status or reload.";
		};
	}

	private String list() {
		String found = bots.isEmpty() ? "No bots found." : "Bots: " + String.join(", ", bots.keySet()) + ".";
		if (skipped.isEmpty()) return found;
		return found + " Skipped " + String.join(", ", skipped) + ": written in Kotlin, which needs the Fabric Language Kotlin mod.";
	}

	private String start(String name) {
		Bot bot = bots.get(name);
		if (bot == null) return "No bot called \"" + name + "\". " + handle("list", "");
		if (Minecraft.getInstance().player == null) return "Join a world first.";
		if (active != null) stop("replaced");
		Object holder = share().putIfAbsent(LOCK, BotLabLoader.ID);
		if (holder != null && !holder.equals(BotLabLoader.ID)) {
			String other = FabricLoader.getInstance().getModContainer(holder.toString()).map(mod -> mod.getMetadata().getName()).orElse(holder.toString());
			return other + " is already doing something; stop it first.";
		}
		Stats stats = new Stats(name);
		Game[] game = new Game[1];
		BotRun run = new BotRun(it -> bot.play(game[0]));
		game[0] = new Game(run, stats);
		active = new Active(run, game[0], stats);
		System.setProperty(LAST_BOT, name);
		return "Started " + name + ".";
	}

	private String stop(String reason) {
		Active now = active;
		if (now == null) return "";
		now.run().stop(reason);
		return finish(now, reason);
	}

	private String finish(Active ended, String reason) {
		active = null;
		ended.game().stopLooking();
		ended.game().release();
		if (BotLabLoader.ID.equals(share().get(LOCK))) share().remove(LOCK);
		Stats stats = ended.stats();
		lastEnd = stats.getBot() + " ended after " + stats.getTime() + ": " + reason;
		log(stats, reason);
		return lastEnd;
	}

	/** Adds one line to botlab/runs.jsonl. */
	private void log(Stats stats, String reason) {
		ServerData server = Minecraft.getInstance().getCurrentServer();
		JsonObject counts = new JsonObject();
		stats.getCounts().forEach(counts::addProperty);
		JsonObject entry = new JsonObject();
		entry.addProperty("bot", stats.getBot());
		entry.addProperty("started", Instant.ofEpochMilli(stats.getStarted()).toString());
		entry.addProperty("seconds", stats.getSeconds());
		entry.addProperty("server", server == null ? "singleplayer" : server.ip);
		entry.addProperty("ended", reason);
		entry.add("counts", counts);
		try {
			Files.createDirectories(folder);
			Files.writeString(folder.resolve("runs.jsonl"), entry + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@Override
	public void onTick() {
		Active now = active;
		if (now == null) return;
		if (!Minecraft.getInstance().player.isAlive()) {
			BotLabLoader.say(stop("died"));
			return;
		}
		now.run().step();
		// The second check: something the script did may have stopped it already.
		if (now.run().isEnded() && active == now) BotLabLoader.say(finish(now, describe(now)));
	}

	private static String describe(Active ended) {
		Throwable error = ended.run().getError();
		if (error == null) return "finished";
		if (error instanceof BotFailed) return error.getMessage();
		if (needsKotlin(error)) return "This script is written in Kotlin. Install the Fabric Language Kotlin mod to run it";
		BotLabLoader.LOG.error("Bot {} crashed", ended.stats().getBot(), error);
		return "crashed: " + error;
	}

	@Override
	public void onFrame() {
		if (active != null && Minecraft.getInstance().player != null) active.game().onFrame();
	}

	@Override
	public void onChat(String text) {
		if (active != null) active.game().onChatLine(text);
	}

	@Override
	public void onKey(int key) {
		if (active != null) active.game().onKeyPressed(key);
	}

	@Override
	public void onBlockChange(BlockPos pos, BlockState before, BlockState after) {
		if (active != null) active.game().onBlockChanged(pos, before, after);
	}

	@Override
	public void onHud(GuiGraphicsExtractor graphics) {
		if (active != null) Overlay.draw(graphics, active.stats());
	}

	/** Kept in the run log, because on a server this is where a kick or ban message shows up. */
	@Override
	public void onDisconnect(@Nullable String reason) {
		if (active != null) BotLabLoader.LOG.info(stop("disconnected: " + (reason == null ? "left the world" : reason)));
	}

	@Override
	public void shutdown(String reason) {
		if (active != null) stop(reason);
	}

	private String status() {
		if (active == null) return "No bot is running; " + lastEnd;
		Stats stats = active.stats();
		String counts = stats.getCounts().entrySet().stream().map(it -> it.getKey() + " " + it.getValue()).collect(Collectors.joining(", "));
		return stats.getBot() + " for " + stats.getTime() + ": " + stats.getStatus() + ". " + counts;
	}

	/** For setting up test worlds. Singleplayer only, so nothing outside the game can type on a server. */
	private static String sendCommand(String command) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.getSingleplayerServer() == null || mc.player == null) return "Only works in singleplayer.";
		mc.player.connection.sendCommand(command);
		return "Sent.";
	}

	/** Opens a flat singleplayer world with cheats on, for trying bots out. */
	private static String openLab() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null) return "Leave this world first.";
		if (mc.getLevelSource().levelExists(LAB_WORLD)) {
			mc.createWorldOpenFlows().openWorld(LAB_WORLD, () -> { });
			return "Opening the lab world.";
		}
		LevelSettings settings = new LevelSettings("BotLab", GameType.SURVIVAL,
				new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
		mc.createWorldOpenFlows().createFreshLevel(LAB_WORLD, settings, new WorldOptions(1, false, false),
				registries -> registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
				new TitleScreen());
		return "Creating the lab world.";
	}

	private static ObjectShare share() {
		return FabricLoader.getInstance().getObjectShare();
	}
}
