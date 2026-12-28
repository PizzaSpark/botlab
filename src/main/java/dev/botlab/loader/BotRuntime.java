package dev.botlab.loader;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** The reloadable part of BotLab, as the loader sees it. All calls happen on the game thread. */
public interface BotRuntime {
	/** Names of the bots that are running. */
	List<String> getRunning();

	/** Names of all bots, for tab completion. */
	Set<String> getBots();

	void onTick();

	void onFrame();

	void onHud(GuiGraphicsExtractor graphics);

	/** Any line that appears in chat, without colors. */
	void onChat(String text);

	/** A key the player pressed while playing, as one of InputConstants.KEY_... */
	void onKey(int key);

	void onBlockChange(BlockPos pos, BlockState before, BlockState after);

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
