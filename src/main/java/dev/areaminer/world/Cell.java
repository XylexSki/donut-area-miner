package dev.areaminer.world;

/** What a block position means to the miner. */
public enum Cell {
	/** Empty: walk and look through. */
	OPEN,
	/** Walkable, but it blocks the crosshair (grass, vines, torches). */
	CLUTTER,
	/** A full block we want and can mine. */
	MINE,
	/** Any other block with a solid top. */
	SOLID,
	/** Neither walkable nor safe to stand on (fences, slabs, unloaded chunks). */
	OBSTACLE,
	WATER,
	LAVA,
	/** Hurts on contact: fire, magma, cactus... */
	HAZARD;

	public boolean passable() {
		return this == OPEN || this == CLUTTER;
	}

	public boolean floor() {
		return this == MINE || this == SOLID;
	}

	public boolean fluid() {
		return this == WATER || this == LAVA;
	}
}
