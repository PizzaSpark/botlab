package dev.botlab;

/** Ends the run with a message for the player. */
public class BotFailed extends RuntimeException {
	public BotFailed(String message) {
		super(message);
	}
}
