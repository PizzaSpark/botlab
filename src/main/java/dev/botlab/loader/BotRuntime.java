package dev.botlab.loader;

import java.nio.file.Path;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

/** The reloadable part of BotLab, as the loader sees it. All calls happen on the game thread. */
public interface BotRuntime {
	/** Name of the bot that is running, if any. */
	@Nullable
	String getRunning();

	void onTick();

	void onFrame();

	void onHud(GuiGraphicsExtractor graphics);

	void onDisconnect(@Nullable String reason);

	/** Handles "/bot ..." and the control server. Returns text to show. */
	String handle(String command, String argument);

	void shutdown(String reason);

	/** Implemented by the runtime as a class named {@link #ENTRY}. */
	interface Factory {
		String ENTRY = "dev.botlab.BotLab";

		/** @param classes the names of every reloadable class, so the runtime can find the bots */
		BotRuntime create(Path folder, ClassLoader loader, Set<String> classes) throws ReflectiveOperationException;
	}
}
