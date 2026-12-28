package dev.botlab.loader;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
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

	@Nullable
	private static BotRuntime runtime;
	private static int generation;
	/** Whether BotLab itself is writing to chat. Scripts don't hear that, or one could answer itself forever. */
	private static boolean talking;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = new KeyMapping.Category(Identifier.fromNamespaceAndPath(ID, "main"));
		KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.botlab.toggle", InputConstants.KEY_F8, category));
		KeyMapping reload = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.botlab.reload", InputConstants.KEY_F9, category));

		ClientLifecycleEvents.CLIENT_STARTED.register(mc -> LOG.info(reload()));
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> guard("shutdown", it -> it.shutdown("game closed")));
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (toggle.consumeClick()) say(command("toggle", ""));
			while (reload.consumeClick()) say(reload());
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
				ClientCommands.literal("bot").then(ClientCommands.argument("action", StringArgumentType.greedyString()).executes(call -> {
					String[] words = StringArgumentType.getString(call, "action").split(" ", 2);
					say(command(words[0], words.length > 1 ? words[1] : ""));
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
		return runtime != null && runtime.getRunning() != null;
	}

	/** Called by the mixin for every drawn frame. */
	public static void onFrame() {
		guard("frame", BotRuntime::onFrame);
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
		if (runtime == null) return "BotLab isn't loaded. Fix the error in the log and reload.";
		try {
			return runtime.handle(name, argument);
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
			return "Reload failed, still using the old version: " + (e.getCause() != null ? e.getCause() : e);
		}
		String resume = runtime == null ? null : runtime.getRunning();
		guard("shutdown", it -> it.shutdown("reloaded"));
		runtime = next;
		generation++;
		return "Loaded version " + generation + ". " + command("list", "") + (resume != null ? " " + command("start", resume) : "");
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
		String botFolders = System.getProperty("botlab.botsDir", FOLDER.resolve("bots").toString());
		for (String folder : botFolders.split(java.io.File.pathSeparator)) Generation.readFolder(Path.of(folder), classes);

		Generation loader = new Generation(classes, BotLabLoader.class.getClassLoader());
		BotRuntime.Factory factory = (BotRuntime.Factory) loader.loadClass(BotRuntime.Factory.ENTRY).getDeclaredConstructor().newInstance();
		return factory.create(FOLDER, loader, loader.names());
	}

	/** Shows a message in the player's own chat. Nobody else sees it. */
	public static void say(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		talking = true;
		try {
			mc.player.sendSystemMessage(Component.literal("[BotLab] " + text));
		} finally {
			talking = false;
		}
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
			say("BotLab stopped after an error (" + where + "): " + e + ". Fix it and reload.");
		}
	}
}
