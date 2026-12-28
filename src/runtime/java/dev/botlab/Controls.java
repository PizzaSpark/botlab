package dev.botlab;

import org.jspecify.annotations.Nullable;

/**
 * Who has the keys, the mouse and the inventory. Several scripts can run at once, but there is only
 * one player: the first script to touch the controls keeps them until it ends. The others can still
 * watch, count, chat and react to events.
 */
final class Controls {
	@Nullable
	private Stats owner;

	void take(Stats script) {
		if (owner == null) owner = script;
		if (owner != script) throw new BotFailed(owner.getBot() + " is already playing, and only one script can use the controls. Stop it first");
	}

	boolean has(Stats script) {
		return owner == script;
	}

	void giveUp(Stats script) {
		if (owner == script) owner = null;
	}
}
