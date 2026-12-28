package dev.botlab;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;

/** What a run has done so far, for the panel and the run log. */
public final class Stats {
	private final String bot;
	private final long started = System.currentTimeMillis();
	private final Map<String, Integer> counts = new LinkedHashMap<>();
	private String status = "Starting";

	public Stats(String bot) {
		this.bot = bot;
	}

	public String getBot() {
		return bot;
	}

	/** When the run started, in milliseconds since 1970. */
	public long getStarted() {
		return started;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	/** Everything counted so far, in the order it was first counted. */
	public Map<String, Integer> getCounts() {
		return counts;
	}

	public void add(String label) {
		add(label, 1);
	}

	public void add(String label, int amount) {
		counts.merge(label, amount, Integer::sum);
	}

	public long getSeconds() {
		return (System.currentTimeMillis() - started) / 1000;
	}

	/** Per hour, or empty until there's enough time to say. */
	public OptionalLong perHour(String label) {
		long passed = getSeconds();
		return passed < 10 ? OptionalLong.empty() : OptionalLong.of(counts.getOrDefault(label, 0) * 3600L / passed);
	}

	/** Time played, such as 0:12:05. */
	public String getTime() {
		long seconds = getSeconds();
		return String.format("%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
	}
}
