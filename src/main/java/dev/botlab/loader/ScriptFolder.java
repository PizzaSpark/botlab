package dev.botlab.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

import com.mojang.blaze3d.Blaze3D;

/** The player's own scripts, in botlab/bots in the game folder. */
final class ScriptFolder {
	static final Path PATH = BotLabLoader.FOLDER.resolve("bots");

	private static final String TEMPLATE = """
			import dev.botlab.Bot;
			import dev.botlab.Game;

			/** Start it with: /bot start %s */
			public class %s implements Bot {
				@Override
				public void play(Game game) {
					game.setStatus("Hello!");
					while (true) {
						// Your script goes here. What it can do: https://botlab-docs.vercel.app/docs/api
						game.tick();
					}
				}
			}
			""";

	private static boolean watching;
	private static int ticks;
	/** What the folder looked like at the last check. */
	private static long seen;

	private ScriptFolder() {
	}

	/** Makes a small script to start from. Never touches one that exists. */
	static String create(String name) {
		String bot = name.toLowerCase(Locale.ROOT);
		if (!bot.matches("[a-z][a-z0-9]*")) return "Give it a name with only letters and numbers, such as /bot new miner";
		String type = Character.toUpperCase(bot.charAt(0)) + bot.substring(1) + "Bot";
		Path file = PATH.resolve(type + ".java");
		if (Files.exists(file)) return type + ".java already exists.";
		try {
			Files.createDirectories(PATH);
			Files.writeString(file, TEMPLATE.formatted(bot, type));
		} catch (IOException e) {
			return "Couldn't write " + file + ": " + e;
		}
		return "Made " + type + ".java. Edit it, press F9, then /bot start " + bot + ". Open the folder with /bot folder.";
	}

	static String open() {
		try {
			Files.createDirectories(PATH);
		} catch (IOException e) {
			return "Couldn't make " + PATH + ": " + e;
		}
		Blaze3D.openPath(PATH);
		return "Opened " + PATH + ".";
	}

	static String toggleWatching() {
		watching = !watching;
		seen = fingerprint();
		return watching ? "Scripts now reload when you save them. /bot watch again turns that off." : "Scripts only reload when you press F9.";
	}

	/** Called every tick. Looks once a second. */
	static void checkForChanges() {
		if (!watching || ++ticks % 20 != 0) return;
		long now = fingerprint();
		if (now == seen) return;
		seen = now;
		BotLabLoader.sayAnswer(BotLabLoader.reload());
	}

	/** Changes when a file is added, removed or saved. */
	private static long fingerprint() {
		if (!Files.isDirectory(PATH)) return 0;
		try (Stream<Path> files = Files.walk(PATH)) {
			return files.filter(Files::isRegularFile).mapToLong(file -> {
				try {
					return 31 * file.hashCode() + Files.getLastModifiedTime(file).toMillis();
				} catch (IOException e) {
					return 0; // deleted just now: the next look sees the difference
				}
			}).sum();
		} catch (IOException e) {
			return seen;
		}
	}
}
