package dev.areaminer.world;

import net.minecraft.core.BlockPos;

/** Inclusive block box. */
public record Area(BlockPos min, BlockPos max) {
	public static Area around(BlockPos feet, int radius, int up, int down) {
		return new Area(feet.offset(-radius, -down, -radius), feet.offset(radius, up, radius));
	}

	public Area inflate(int by) {
		return new Area(min.offset(-by, -by, -by), max.offset(by, by, by));
	}

	public boolean contains(BlockPos p) {
		return p.getX() >= min.getX() && p.getX() <= max.getX()
				&& p.getY() >= min.getY() && p.getY() <= max.getY()
				&& p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
	}
}
