package dev.botlab;

/** A block position for {@link PathFinder}. */
public record Cell(int x, int y, int z) {
	Cell plus(int dx, int dy, int dz) {
		return new Cell(x + dx, y + dy, z + dz);
	}
}
