package dev.botlab;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/**
 * Runs one script in turns with the game. The script has its own thread, but only one of the two is
 * ever working: the game waits while the script thinks, and the script waits between ticks. So a
 * script can read the world without it changing halfway. Free of Minecraft code.
 *
 * <p>Some game actions only work on the game's own thread. {@link #onGame} runs those there.
 */
public final class BotRun {
	/** What a run plays. */
	public interface Script {
		void play(BotRun run) throws Exception;
	}

	private final Script script;
	private final long patienceMillis;
	private final Semaphore scriptTurn = new Semaphore(0);
	private final Semaphore gameTurn = new Semaphore(0);

	@Nullable
	private Thread thread;
	/** Work the script wants done on the game thread, if that's why it paused. */
	@Nullable
	private Runnable job;
	private boolean inJob;
	private volatile boolean ended;
	private volatile boolean abandoned;
	@Nullable
	private volatile String stopReason;
	@Nullable
	private volatile Throwable error;

	public BotRun(Script script) {
		this(script, 5000);
	}

	/** @param patienceMillis how long the script may keep the game waiting before it's given up on */
	BotRun(Script script, long patienceMillis) {
		this.script = script;
		this.patienceMillis = patienceMillis;
	}

	// ------------------------------------------------------------ for the script

	/** Pauses the script until the next game tick. */
	public void tick() {
		checkStopped();
		pass();
		checkStopped();
	}

	/** Runs something on the game's thread and waits for the answer. */
	public <T> T onGame(Supplier<T> action) {
		if (Thread.currentThread() != thread) return action.get();
		checkAbandoned();
		Object[] answer = new Object[1];
		Throwable[] problem = new Throwable[1];
		job = () -> {
			try {
				answer[0] = action.get();
			} catch (Throwable e) {
				problem[0] = e;
			}
		};
		pass();
		if (problem[0] instanceof RuntimeException e) throw e;
		if (problem[0] instanceof Error e) throw e;
		@SuppressWarnings("unchecked")
		T result = (T) answer[0];
		return result;
	}

	/** Ends a script that was given up on, as soon as it touches the game again. */
	void checkAbandoned() {
		if (abandoned && Thread.currentThread() == thread) throw new BotStopped("given up on");
	}

	private void checkStopped() {
		checkAbandoned();
		String reason = stopReason;
		if (reason != null) throw new BotStopped(reason);
	}

	/** Gives the turn to the game and waits to get it back. */
	private void pass() {
		gameTurn.release();
		try {
			scriptTurn.acquire();
		} catch (InterruptedException e) {
			throw new BotStopped("interrupted");
		}
		checkAbandoned();
	}

	private void runScript() {
		try {
			script.play(this);
		} catch (Throwable e) {
			if (!abandoned) error = e;
		}
		ended = true;
		gameTurn.release();
	}

	// ------------------------------------------------------------ for the game

	/** Lets the script play until it pauses. Called by the game every tick. */
	public void step() {
		if (ended) return;
		if (thread == null) {
			thread = Thread.ofPlatform().name("BotLab script").daemon().unstarted(this::runScript);
			thread.setContextClassLoader(getClass().getClassLoader());
			thread.start();
		} else {
			scriptTurn.release();
		}
		awaitScript();
	}

	private void awaitScript() {
		while (true) {
			boolean paused;
			try {
				paused = gameTurn.tryAcquire(patienceMillis, TimeUnit.MILLISECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				paused = false;
			}
			if (!paused) {
				error = new BotFailed("The script ran for " + patienceMillis / 1000 + " seconds without pausing, so it was stopped. Add tick() to its loop");
				abandoned = true;
				ended = true;
				thread.interrupt();
				return;
			}
			Runnable next = job;
			if (next == null) return;
			job = null;
			inJob = true;
			next.run();
			inJob = false;
			scriptTurn.release();
		}
	}

	/** Ends the script right away, so its {@code finally} blocks run. */
	public void stop(String reason) {
		if (ended) return;
		stopReason = reason;
		// Stopped by something the script itself did: it ends at its next pause, before step() returns.
		if (inJob) return;
		if (thread == null) {
			error = new BotStopped(reason);
			ended = true;
		} else {
			step();
		}
	}

	/** Whether the script is over, however it ended. */
	public boolean isEnded() {
		return ended;
	}

	/** Why the script ended early, or null if it simply finished. */
	@Nullable
	public Throwable getError() {
		return error;
	}
}
