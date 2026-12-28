package dev.botlab;

/**
 * A script. Compile a class that implements this, load it with F9, and start it with "/bot start name".
 *
 * <p>Code in {@link #play} reads top to bottom: calls like {@link Game#walkTo} pause the script, not
 * the game. Every loop must pause somewhere, for example with {@link Game#tick()}.
 *
 * <p>Works from Java and Kotlin. The class needs a public constructor without parameters.
 */
public interface Bot {
	/** What to type after "/bot start". MinerBot is "miner" unless you change it. */
	default String getName() {
		String name = getClass().getSimpleName();
		return (name.endsWith("Bot") ? name.substring(0, name.length() - 3) : name).toLowerCase(java.util.Locale.ROOT);
	}

	/** Plays until it returns, fails, or is stopped. Use {@code finally} to clean up. */
	void play(Game game) throws Exception;
}
