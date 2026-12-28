package dev.botlab.loader;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The permanent part of BotLab. It owns the hooks into Minecraft and passes them to the current
 * {@link BotRuntime}, which can be replaced while the game runs.
 */
public final class BotLabLoader implements ClientModInitializer {
	public static final String ID = "botlab";
	public static final Logger LOG = LoggerFactory.getLogger("BotLab");
	public static final Path FOLDER = FabricLoader.getInstance().getGameDir().resolve("botlab");

	/** Makes our lines easy to tell from the rest of the chat. The panel uses the same coral. */
	private static final int TAG = 0xFF7A59;
	private static final int TEXT = 0xD0D0D6;
	private static final int DONE = 0x7ED67E;
	private static final int PROBLEM = 0xFF6B6B;
	private static final List<String> ACTIONS = List.of("list", "start", "stop", "status", "reload", "new", "folder", "watch");

	@Nullable
	private static BotRuntime runtime;
	private static int generation;
	/** Mistakes in scripts that were left out when BotLab loaded. */
	private static List<String> problems = List.of();
	/** The .java files in the version that is loaded now. */
	private static Set<String> loadedSources = Set.of();
	/** Whether BotLab itself is writing to chat. Scripts don't hear that, or one could answer itself forever. */
	private static boolean talking;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = new KeyMapping.Category(Identifier.fromNamespaceAndPath(ID, "main"));
		KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.botlab.toggle", InputConstants.KEY_F8, category));
		KeyMapping reload = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.botlab.reload", InputConstants.KEY_F9, category));

		ClientPermission.listen();
		ClientLifecycleEvents.CLIENT_STARTED.register(mc -> LOG.info(reload()));
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> guard("shutdown", it -> it.shutdown("game closed")));
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (toggle.consumeClick()) sayAnswer(command("toggle", ""));
			while (reload.consumeClick()) sayAnswer(reload());
			ScriptFolder.checkForChanges();
			if (isBotRunning() && mc.player != null && !ClientPermission.isAllowed()) {
				guard("permission", it -> it.shutdown("the server no longer allows scripts"));
				sayProblem("The server no longer allows scripts, so the bot stopped.");
			}
			if (mc.player != null && !mc.isPaused()) guard("tick", BotRuntime::onTick);
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "overlay"),
				(graphics, delta) -> guard("overlay", it -> it.onHud(graphics)));
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, type, time) -> onChat(message));
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) onChat(message);
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> {
			DisconnectionDetails details = listener.getConnection().getDisconnectionDetails();
			guard("disconnect", it -> it.onDisconnect(details == null ? null : details.reason().getString()));
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
				ClientCommands.literal("bot").then(ClientCommands.argument("action", StringArgumentType.greedyString()).suggests((call, builder) -> suggest(builder)).executes(call -> {
					String[] words = StringArgumentType.getString(call, "action").split(" ", 2);
					sayAnswer(command(words[0], words.length > 1 ? words[1] : ""));
					return 1;
				}))));
		if ("true".equals(System.getProperty("botlab.control"))) {
			try {
				ControlServer.start();
			} catch (Exception e) {
				LOG.error("The control server didn't start", e);
			}
		}
	}

	public static boolean isBotRunning() {
		return runtime != null && !runtime.getRunning().isEmpty();
	}

	/** Called by the mixin for every drawn frame. */
	public static void onFrame() {
		guard("frame", BotRuntime::onFrame);
	}

	private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder builder) {
		String typed = builder.getRemaining();
		int space = typed.indexOf(' ');
		if (space < 0) return SharedSuggestionProvider.suggest(ACTIONS, builder);
		String action = typed.substring(0, space);
		SuggestionsBuilder rest = builder.createOffset(builder.getStart() + space + 1);
		if (runtime != null && action.equals("start")) return SharedSuggestionProvider.suggest(runtime.getBots(), rest);
		if (runtime != null && action.equals("stop")) return SharedSuggestionProvider.suggest(runtime.getRunning(), rest);
		return Suggestions.empty();
	}

	private static void onChat(Component message) {
		if (talking || !isBotRunning()) return;
		String text = ChatFormatting.stripFormatting(message.getString());
		guard("chat", it -> it.onChat(text));
	}

	/** Called by the mixin. Keys typed into a menu or the chat box don't count. */
	public static void onKey(int key) {
		if (isBotRunning() && Minecraft.getInstance().gui.screen() == null) guard("key", it -> it.onKey(key));
	}

	/** Called by the mixin. */
	public static void onBlockChange(BlockPos pos, BlockState before, BlockState after) {
		if (isBotRunning()) guard("block change", it -> it.onBlockChange(pos.immutable(), before, after));
	}

	public static String command(String name, String argument) {
		if (name.equals("reload")) return reload();
		switch (name) {
			case "new" -> {
				return ScriptFolder.create(argument);
			}
			case "folder" -> {
				return ScriptFolder.open();
			}
			case "watch" -> {
				return ScriptFolder.toggleWatching();
			}
			default -> { }
		}
		if (runtime == null) return "BotLab isn't loaded. Fix the error in the log and reload.";
		boolean starts = name.equals("start") || (name.equals("toggle") && !isBotRunning());
		if (starts && Minecraft.getInstance().player != null && !ClientPermission.isAllowed()) return ClientPermission.NEEDED;
		try {
			String answer = runtime.handle(name, argument);
			return name.equals("list") && !problems.isEmpty() ? answer + " Left out: " + String.join("; ", problems) + "." : answer;
		} catch (Throwable e) {
			LOG.error("Command {} failed", name, e);
			return name + " failed: " + e;
		}
	}

	/** Loads a fresh copy of the runtime and bots. If that fails, the old copy keeps running. */
	public static String reload() {
		BotRuntime next;
		try {
			next = load();
		} catch (Throwable e) {
			LOG.error("Reload failed", e);
			String why = e instanceof BrokenScripts ? e.getMessage() : String.valueOf(e.getCause() != null ? e.getCause() : e);
			return (runtime == null ? "Couldn't load: " : "Reload failed, still using the old version: ") + why;
		}
		List<String> resume = runtime == null ? List.of() : List.copyOf(runtime.getRunning());
		guard("shutdown", it -> it.shutdown("reloaded"));
		runtime = next;
		generation++;
		return "Loaded version " + generation + ". " + command("list", "")
				+ resume.stream().map(name -> " " + command("start", name)).collect(Collectors.joining());
	}

	private static BotRuntime load() throws Exception {
		Map<String, byte[]> classes = new HashMap<>();
		String runtimeFolder = System.getProperty("botlab.runtimeDir");
		if (runtimeFolder != null) {
			Generation.readFolder(Path.of(runtimeFolder), classes);
		} else {
			InputStream zip = BotLabLoader.class.getResourceAsStream("/botlab-runtime.zip");
			if (zip == null) throw new IllegalStateException("BotLab's jar is missing its runtime");
			Generation.readZip(zip, classes);
		}
		// In development there are two folders: one for compiled Java, one for compiled Kotlin.
		Set<Path> botFolders = new LinkedHashSet<>();
		String extra = System.getProperty("botlab.botsDir");
		if (extra != null) {
			for (String folder : extra.split(File.pathSeparator)) botFolders.add(Path.of(folder));
		}
		botFolders.add(ScriptFolder.PATH);
		Map<String, String> sources = new HashMap<>();
		for (Path folder : botFolders) {
			Generation.readFolder(folder, classes);
			Generation.readSources(folder, sources);
		}
		ScriptCompiler.Result compiled = ScriptCompiler.compile(sources, classes, BotLabLoader.class.getClassLoader());
		// A script that worked before keeps its old version, so everything does. One that never worked is only left out.
		if (compiled.broken().stream().anyMatch(loadedSources::contains)) throw new BrokenScripts(String.join("; ", compiled.problems()));
		classes.putAll(compiled.classes());

		Generation loader = new Generation(classes, BotLabLoader.class.getClassLoader());
		BotRuntime.Factory factory = (BotRuntime.Factory) loader.loadClass(BotRuntime.Factory.ENTRY).getDeclaredConstructor().newInstance();
		BotRuntime created = factory.create(FOLDER, loader, loader.names());
		problems = compiled.problems();
		sources.keySet().removeAll(compiled.broken());
		loadedSources = Set.copyOf(sources.keySet());
		return created;
	}

	private static final class BrokenScripts extends Exception {
		private BrokenScripts(String message) {
			super(message);
		}
	}

	/** Shows a message in the player's own chat. Nobody else sees it. */
	public static void say(String text) {
		say(text, TEXT);
	}

	/** For when a script did what it set out to do. */
	public static void sayDone(String text) {
		say(text, DONE);
	}

	/** For anything the player may have to fix. */
	public static void sayProblem(String text) {
		say(text, PROBLEM);
	}

	private static void say(String text, int color) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		talking = true;
		try {
			mc.player.sendSystemMessage(Component.empty()
					.append(Component.literal("[BotLab] ").withColor(TAG))
					.append(Component.literal(text).withColor(color)));
		} finally {
			talking = false;
		}
	}

	/** Says what a command answered. */
	static void sayAnswer(String text) {
		boolean problem = text.equals(ClientPermission.NEEDED) || text.startsWith("Reload failed") || text.startsWith("Couldn't") || text.contains(" failed: ");
		say(text, problem ? PROBLEM : TEXT);
	}


	/** A mistake in reloadable code must never crash the game: drop the runtime and wait for a fixed one. */
	private static void guard(String where, Consumer<BotRuntime> call) {
		BotRuntime current = runtime;
		if (current == null) return;
		try {
			call.accept(current);
		} catch (Throwable e) {
			LOG.error("BotLab's runtime failed in {}", where, e);
			runtime = null;
			// Still let go of held keys and the shared lock, and log the run.
			try {
				current.shutdown("BotLab error: " + e);
			} catch (Throwable again) {
				LOG.error("Cleaning up failed too", again);
			}
			sayProblem("BotLab stopped after an error (" + where + "): " + e + ". Fix it and reload.");
		}
	}
}
