package dev.botlab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

class RuntimeTest {
	@Test
	void scriptPausesBetweenTicksAndFinishes() {
		List<Integer> seen = new ArrayList<>();
		BotRun run = new BotRun(it -> {
			for (int i = 0; i < 3; i++) {
				seen.add(i);
				it.tick();
			}
		});
		run.step();
		assertEquals(List.of(0), seen);
		for (int i = 0; i < 3; i++) run.step();
		assertEquals(List.of(0, 1, 2), seen);
		assertTrue(run.isEnded());
		assertNull(run.getError());
	}

	@Test
	void scriptAndGameNeverWorkAtTheSameTime() {
		// A plain counter: with both threads working at once, some of these would get lost.
		int[] count = new int[1];
		BotRun run = new BotRun(it -> {
			while (true) {
				for (int i = 0; i < 100; i++) count[0]++;
				it.tick();
			}
		});
		for (int tick = 0; tick < 5000; tick++) {
			run.step();
			for (int i = 0; i < 100; i++) count[0]++;
		}
		run.stop("test");
		assertEquals(5000 * 200, count[0]);
	}

	@Test
	void stoppingRunsFinallyBlocksAtOnce() {
		AtomicBoolean cleaned = new AtomicBoolean();
		BotRun run = new BotRun(it -> {
			try {
				while (true) it.tick();
			} finally {
				it.onGame(() -> null); // cleaning up may still use the game
				cleaned.set(true);
			}
		});
		run.step();
		run.stop("test");
		assertTrue(cleaned.get());
		assertTrue(run.isEnded());
		assertInstanceOf(BotStopped.class, run.getError());
	}

	@Test
	void gameActionsRunOnTheGameThread() {
		Thread game = Thread.currentThread();
		Thread[] seen = new Thread[2];
		String[] caught = new String[1];
		BotRun run = new BotRun(it -> {
			seen[0] = Thread.currentThread();
			seen[1] = it.onGame(Thread::currentThread);
			try {
				it.onGame(() -> {
					throw new IllegalStateException("from the game");
				});
			} catch (IllegalStateException e) {
				caught[0] = e.getMessage();
			}
		});
		run.step();
		assertNotSame(game, seen[0]);
		assertSame(game, seen[1]);
		assertEquals("from the game", caught[0]);
		assertNull(run.getError());
	}

	@Test
	void scriptCanCauseItsOwnStop() {
		BotRun[] run = new BotRun[1];
		AtomicBoolean wentOn = new AtomicBoolean();
		run[0] = new BotRun(it -> {
			it.onGame(() -> {
				run[0].stop("left the world");
				return null;
			});
			it.tick();
			wentOn.set(true);
		});
		run[0].step();
		assertTrue(run[0].isEnded());
		assertFalse(wentOn.get());
	}

	@Test
	void scriptThatNeverPausesIsGivenUpOn() throws InterruptedException {
		Thread[] thread = new Thread[1];
		BotRun run = new BotRun(it -> {
			thread[0] = Thread.currentThread();
			while (true) it.checkAbandoned();
		}, 200);
		run.step();
		assertTrue(run.isEnded());
		assertInstanceOf(BotFailed.class, run.getError());
		thread[0].join(2000);
		assertFalse(thread[0].isAlive());
	}

	@Test
	void aimingNeverOvershootsAndGetsThere() {
		double left = Angles.wrap(170.0 - -170.0);
		assertEquals(-20, left, 1e-9);
		for (int i = 0; i < 60; i++) {
			double step = Angles.step(left, 1 / 60.0);
			assertTrue(Math.abs(step) <= Math.abs(left));
			left -= step;
		}
		assertEquals(0, left, 0.01);
	}

	@Test
	void keysMatchTheDirection() {
		assertEquals(Set.of(Move.FORWARD), Angles.keys(0, 10));
		assertEquals(Set.of(Move.RIGHT), Angles.keys(0, 90));
		assertEquals(Set.of(Move.BACK), Angles.keys(170, -10));
		assertEquals(Set.of(Move.FORWARD, Move.LEFT), Angles.keys(0, -45));
	}

	@Test
	void pathsAreAsShortAsABruteForceSearch() {
		Random random = new Random(7);
		Cell start = new Cell(0, 0, 0);
		Cell goal = new Cell(8, 0, 8);
		int found = 0;
		for (int round = 0; round < 200; round++) {
			Set<Cell> blocked = new HashSet<>();
			for (int i = 1; i < 81; i++) {
				if (random.nextInt(100) < 30) blocked.add(new Cell(i % 9, 0, i / 9));
			}
			// Walls are three high, and there is no floor to drop to outside.
			Predicate<Cell> open = c -> c.x() >= 0 && c.x() < 9 && c.z() >= 0 && c.z() < 9 && !blocked.contains(new Cell(c.x(), 0, c.z()));
			Predicate<Cell> stand = c -> c.y() == 0 && open.test(c);
			List<Cell> path = new PathFinder(stand, open).find(start, c -> PathFinder.distance(c, goal), goal::equals);
			Double best = bruteForce(stand, start, goal);
			if (best == null) {
				assertNull(path);
				continue;
			}
			found++;
			double length = 0;
			for (int i = 1; i < path.size(); i++) length += PathFinder.distance(path.get(i - 1), path.get(i));
			assertEquals(best, length, 1e-6);
		}
		assertTrue(found > 20, "too few fields had a way through: " + found);
	}

	/** Bellman-Ford: relax every edge until nothing changes. */
	private static Double bruteForce(Predicate<Cell> stand, Cell start, Cell goal) {
		Map<Cell, Double> cost = new HashMap<>(Map.of(start, 0.0));
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Map.Entry<Cell, Double> known : List.copyOf(cost.entrySet())) {
				Cell c = known.getKey();
				for (int dx = -1; dx <= 1; dx++) {
					for (int dz = -1; dz <= 1; dz++) {
						Cell n = c.plus(dx, 0, dz);
						if (!stand.test(n) || !stand.test(c.plus(dx, 0, 0)) || !stand.test(c.plus(0, 0, dz))) continue;
						double total = known.getValue() + PathFinder.distance(c, n);
						if (total < cost.getOrDefault(n, Double.MAX_VALUE) - 1e-9) {
							cost.put(n, total);
							changed = true;
						}
					}
				}
			}
		}
		return cost.get(goal);
	}

	@Test
	void eventsWaitForTheScriptAndHandlersNeverOverlap() {
		Events events = new Events();
		Events.Kind<String> chat = events.new Kind<>();
		List<String> heard = new ArrayList<>();
		chat.happened("before anyone listens");
		chat.handle(line -> {
			heard.add("start " + line);
			if (line.equals("a")) {
				chat.happened("during");
				events.deliver(); // what a pause inside a handler does
			}
			heard.add("end " + line);
		});
		chat.happened("a");
		chat.happened("b");
		assertEquals(List.of(), heard);
		events.deliver();
		assertEquals(List.of("start a", "end a", "start b", "end b"), heard);
		events.deliver();
		assertEquals(List.of("start during", "end during"), heard.subList(4, 6));
	}

	@Test
	void aFailingHandlerEndsTheScriptAndLaterEventsStillWork() {
		Events events = new Events();
		Events.Kind<Integer> kind = events.new Kind<>();
		List<Integer> seen = new ArrayList<>();
		kind.handle(it -> {
			if (it == 1) throw new BotFailed("one");
			seen.add(it);
		});
		kind.happened(1);
		kind.happened(2);
		org.junit.jupiter.api.Assertions.assertThrows(BotFailed.class, events::deliver);
		events.deliver();
		assertEquals(List.of(2), seen);
	}
}
