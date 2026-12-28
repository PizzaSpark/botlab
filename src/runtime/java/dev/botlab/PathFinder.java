package dev.botlab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import org.jspecify.annotations.Nullable;

/** Shortest walking route (A*): flat and diagonal steps, one block up, up to three down. */
public final class PathFinder {
	private static final double DIAGONAL = Math.sqrt(2);
	/** Gives up after looking at this many positions. */
	private static final int LIMIT = 20_000;

	private record Step(Cell to, double price) {
	}

	private record Candidate(Cell cell, double total) {
	}

	private final Predicate<Cell> canStand;
	private final Predicate<Cell> isOpen;

	/**
	 * @param canStand whether a player can stand with their feet in this position
	 * @param isOpen whether a player's body can pass through this position
	 */
	public PathFinder(Predicate<Cell> canStand, Predicate<Cell> isOpen) {
		this.canStand = canStand;
		this.isOpen = isOpen;
	}

	/**
	 * @param distance must never be more than the real walking distance left to a goal
	 * @return every position from start to goal, or null if there is no way
	 */
	@Nullable
	public List<Cell> find(Cell start, ToDoubleFunction<Cell> distance, Predicate<Cell> isGoal) {
		Map<Cell, Double> cost = new HashMap<>(Map.of(start, 0.0));
		Map<Cell, Cell> from = new HashMap<>();
		Set<Cell> done = new HashSet<>();
		PriorityQueue<Candidate> open = new PriorityQueue<>(Comparator.comparingDouble(Candidate::total));
		open.add(new Candidate(start, distance.applyAsDouble(start)));
		while (!open.isEmpty() && done.size() < LIMIT) {
			Cell here = open.poll().cell();
			if (!done.add(here)) continue;
			if (isGoal.test(here)) return route(here, from);
			for (Step step : steps(here)) {
				double total = cost.get(here) + step.price();
				if (total < cost.getOrDefault(step.to(), Double.MAX_VALUE)) {
					cost.put(step.to(), total);
					from.put(step.to(), here);
					open.add(new Candidate(step.to(), total + distance.applyAsDouble(step.to())));
				}
			}
		}
		return null;
	}

	private static List<Cell> route(Cell goal, Map<Cell, Cell> from) {
		List<Cell> route = new ArrayList<>();
		for (Cell cell = goal; cell != null; cell = from.get(cell)) route.add(cell);
		Collections.reverse(route);
		return route;
	}

	private List<Step> steps(Cell c) {
		List<Step> steps = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) continue;
				Cell side = c.plus(dx, 0, dz);
				if (dx != 0 && dz != 0) {
					// Diagonals only on flat ground with both corners walkable, so nothing gets clipped.
					if (canStand.test(side) && canStand.test(c.plus(dx, 0, 0)) && canStand.test(c.plus(0, 0, dz))) steps.add(new Step(side, DIAGONAL));
					continue;
				}
				if (canStand.test(side)) {
					steps.add(new Step(side, 1));
					continue;
				}
				Cell up = side.plus(0, 1, 0);
				if (canStand.test(up) && isOpen.test(c.plus(0, 2, 0))) steps.add(new Step(up, 2));
				if (isOpen.test(side) && isOpen.test(up)) addDrop(side, steps);
			}
		}
		return steps;
	}

	private void addDrop(Cell side, List<Step> steps) {
		for (int drop = 1; drop <= 3; drop++) {
			Cell down = side.plus(0, -drop, 0);
			if (canStand.test(down)) {
				steps.add(new Step(down, 1 + drop * 0.5));
				return;
			}
			if (!isOpen.test(down)) return;
		}
	}

	/** Walking distance on flat, open ground. */
	public static double distance(Cell a, Cell b) {
		int dx = Math.abs(a.x() - b.x());
		int dz = Math.abs(a.z() - b.z());
		return Math.max(dx, dz) + (DIAGONAL - 1) * Math.min(dx, dz);
	}
}
