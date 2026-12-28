package dev.botlab;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.function.Consumer;

/**
 * Things that happened in the game, waiting for the script. The game adds them as they happen, and
 * the script's handlers get them when it next pauses, so a handler never interrupts the script
 * halfway through something. Free of Minecraft code.
 */
final class Events {
	/** More than this between two pauses, and the rest are dropped rather than filling the memory. */
	private static final int LIMIT = 10_000;

	/** One kind of event, with the handlers for it. */
	final class Kind<T> {
		private final List<Consumer<? super T>> handlers = new ArrayList<>();

		void handle(Consumer<? super T> handler) {
			handlers.add(handler);
		}

		boolean hasHandlers() {
			return !handlers.isEmpty();
		}

		void happened(T event) {
			if (!handlers.isEmpty() && waiting.size() < LIMIT) waiting.add(() -> List.copyOf(handlers).forEach(it -> it.accept(event)));
		}
	}

	private final Queue<Runnable> waiting = new ArrayDeque<>();
	private boolean delivering;

	/**
	 * Hands over what has happened so far. A handler may pause the script itself: events that arrive
	 * meanwhile wait until it's done, so handlers never overlap.
	 */
	void deliver() {
		if (delivering) return;
		delivering = true;
		try {
			// Only what's here now, so handlers that cause new events can't keep this going forever.
			for (int left = waiting.size(); left > 0; left--) waiting.remove().run();
		} finally {
			delivering = false;
		}
	}
}
