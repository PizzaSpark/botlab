package dev.botlab;

/** Thrown inside a script when it's told to stop. Don't catch it. */
public class BotStopped extends RuntimeException {
	public BotStopped(String reason) {
		super(reason);
	}
}
